package archivefever.server.passage;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pictures of the lines a reader picked on a page photo: cut out when the passage is
 * saved, kept as a JPEG under the data directory, and gone with the passage.
 */
@Component
public class PassageClips {

	/**
	 * Where a picked line is on the photo, as parts of the photo's width and height (0 to 1).
	 */
	public record Box(Double x, Double y, Double w, Double h) {
	}

	/** Room left around the picked lines: this much of the photo's width at each side... */
	static final double SIDE_MARGIN = 0.015;

	/** ...and this much of its height above and below. */
	static final double END_MARGIN = 0.03;

	static final int MAX_WIDTH = 1080;

	static final float QUALITY = 0.85f;

	/** A cut smaller than this either way is not a picture of a line. */
	static final int MIN_SIZE = 8;

	private static final Logger log = LoggerFactory.getLogger(PassageClips.class);

	private final Path directory;

	private final PassageRepository passages;

	PassageClips(@Value("${archivefever.data-dir}") String dataDirectory, PassageRepository passages) {
		this.directory = Path.of(dataDirectory, "passages");
		this.passages = passages;
	}

	/**
	 * Cuts the picked lines out of the photo and keeps the picture for the passage. Anything
	 * wrong with the photo or the boxes leaves the passage without one; the passage itself
	 * is already saved and stays so.
	 *
	 * @param photo a JPEG or PNG, base64, optionally as a data URL
	 * @return whether there is a picture now
	 */
	@Transactional
	public boolean save(long passageId, String photo, List<Box> lines) {
		try {
			Optional<byte[]> clip = cut(photo, lines);
			if (clip.isEmpty()) {
				return false;
			}
			Passage passage = passages.findById(passageId).orElse(null);
			if (passage == null) {
				return false;
			}
			Files.createDirectories(directory);
			String file = passageId + ".jpg";
			Files.write(directory.resolve(file), clip.get());
			passage.clipped(file);
			return true;
		}
		catch (IOException | RuntimeException failed) {
			log.warn("No picture for passage {}: {}", passageId, failed.toString());
			return false;
		}
	}

	/** The picture of a passage's picked lines, if there is one. */
	public Optional<byte[]> read(long passageId) {
		Path file = directory.resolve(passageId + ".jpg");
		try {
			return Files.exists(file) ? Optional.of(Files.readAllBytes(file)) : Optional.empty();
		}
		catch (IOException unreadable) {
			throw new UncheckedIOException(unreadable);
		}
	}

	@EventListener
	void on(PassagesRemoved removed) {
		for (Long id : removed.passageIds()) {
			try {
				Files.deleteIfExists(directory.resolve(id + ".jpg"));
			}
			catch (IOException stuck) {
				log.warn("The picture of removed passage {} could not be deleted: {}", id, stuck.toString());
			}
		}
	}

	/** The JPEG of the picked lines, or nothing when the photo or the boxes make no picture. */
	static Optional<byte[]> cut(String photo, List<Box> lines) throws IOException {
		if (photo == null || photo.isBlank() || lines == null || lines.isEmpty()) {
			return Optional.empty();
		}
		String data = photo.startsWith("data:") ? photo.substring(photo.indexOf(',') + 1) : photo;
		BufferedImage page;
		try {
			page = ImageIO.read(new ByteArrayInputStream(Base64.getMimeDecoder().decode(data)));
		}
		catch (IllegalArgumentException notBase64) {
			return Optional.empty();
		}
		if (page == null) {
			return Optional.empty();
		}
		double left = 1, top = 1, right = 0, bottom = 0;
		for (Box box : lines) {
			if (box == null || !finite(box.x(), box.y(), box.w(), box.h()) || box.w() <= 0 || box.h() <= 0) {
				continue;
			}
			double x0 = clamp(box.x()), y0 = clamp(box.y()), x1 = clamp(box.x() + box.w()), y1 = clamp(box.y() + box.h());
			if (x1 <= x0 || y1 <= y0) {
				continue;
			}
			left = Math.min(left, x0);
			top = Math.min(top, y0);
			right = Math.max(right, x1);
			bottom = Math.max(bottom, y1);
		}
		if (right <= left || bottom <= top) {
			return Optional.empty();
		}
		int x = (int) Math.round(clamp(left - SIDE_MARGIN) * page.getWidth());
		int y = (int) Math.round(clamp(top - END_MARGIN) * page.getHeight());
		int width = (int) Math.round(clamp(right + SIDE_MARGIN) * page.getWidth()) - x;
		int height = (int) Math.round(clamp(bottom + END_MARGIN) * page.getHeight()) - y;
		if (width < MIN_SIZE || height < MIN_SIZE) {
			return Optional.empty();
		}
		double scale = Math.min(1, (double) MAX_WIDTH / width);
		int outWidth = Math.max(1, (int) Math.round(width * scale));
		int outHeight = Math.max(1, (int) Math.round(height * scale));
		BufferedImage clip = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = clip.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(page, 0, 0, outWidth, outHeight, x, y, x + width, y + height, null);
		g.dispose();
		return Optional.of(jpeg(clip));
	}

	private static byte[] jpeg(BufferedImage picture) throws IOException {
		Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
		ImageWriter writer = writers.next();
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
			writer.setOutput(stream);
			ImageWriteParam param = writer.getDefaultWriteParam();
			param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			param.setCompressionQuality(QUALITY);
			writer.write(null, new IIOImage(picture, null, null), param);
		}
		finally {
			writer.dispose();
		}
		return out.toByteArray();
	}

	private static boolean finite(Double... values) {
		for (Double value : values) {
			if (value == null || !Double.isFinite(value)) {
				return false;
			}
		}
		return true;
	}

	private static double clamp(double value) {
		return Math.max(0, Math.min(1, value));
	}

}
