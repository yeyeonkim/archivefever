package archivefever.server.passage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import archivefever.server.auth.SignedIn;
import archivefever.server.book.BookService;
import archivefever.server.library.LibraryService;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

/** The picture of the lines a reader picked, cut from the page photo the phone sends with a passage. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class PassageClipTests {

	private static final ParameterizedTypeReference<Map<String, Object>> OBJECT = new ParameterizedTypeReference<>() {
	};

	private static final String BOOK = "9791100000342";

	/** One picked line across most of the page, half way down. */
	private static final List<Map<String, Double>> ONE_LINE = List.of(Map.of("x", 0.1, "y", 0.5, "w", 0.8, "h", 0.05));

	@Value("${local.server.port}")
	private int port;

	@Value("${archivefever.data-dir}")
	private String dataDirectory;

	@Autowired
	private BookService books;

	@Autowired
	private LibraryService library;

	@Test
	void aPickedLineBecomesAClip() throws IOException {
		RestClient reader = SignedIn.client(port, "clip1");
		long passage = save(reader, "clip1", photo(800, 600), ONE_LINE);

		ResponseEntity<byte[]> clip = clip(reader, passage);
		assertThat(clip.getStatusCode().value()).isEqualTo(200);
		assertThat(clip.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_JPEG);
		BufferedImage picture = ImageIO.read(new ByteArrayInputStream(clip.getBody()));
		// The line with 1.5% of the width on each side and 3% of the height above and below.
		assertThat(picture.getWidth()).isCloseTo(664, within(2));
		assertThat(picture.getHeight()).isCloseTo(66, within(2));
		assertThat(hasClip(reader, passage)).isTrue();
	}

	@Test
	void aWidePhotoIsMadeNarrowerAndTheBoxesAreKeptInside() throws IOException {
		RestClient reader = SignedIn.client(port, "clip2");
		long passage = save(reader, "clip2", photo(3000, 4000),
				List.of(Map.of("x", -0.2, "y", 0.2, "w", 1.5, "h", 0.1), Map.of("x", 0.2, "y", 0.35, "w", 0.5, "h", 0.05)));

		BufferedImage picture = ImageIO.read(new ByteArrayInputStream(clip(reader, passage).getBody()));
		assertThat(picture.getWidth()).isEqualTo(1080);
		// From 0.17 to 0.43 of 4000 pixels, scaled by 1080/3000.
		assertThat(picture.getHeight()).isCloseTo(374, within(3));
	}

	@Test
	void aBadPhotoStillSavesThePassage() throws IOException {
		RestClient reader = SignedIn.client(port, "clip3");
		String photo = photo(400, 300);

		for (Map<String, Object> body : List.of(body(null, ONE_LINE), body("%%% not base64", ONE_LINE),
				body(Base64.getEncoder().encodeToString("not a picture".getBytes()), ONE_LINE), body(photo, List.of()),
				body(photo, null), body(photo, List.of(Map.of("x", 2.0, "y", 2.0, "w", 1.0, "h", 1.0))),
				body(photo, List.of(Map.of("x", 0.5, "y", 0.5, "w", 0.0, "h", 0.1))))) {
			long passage = post(reader, "clip3", body);
			assertThat(clip(reader, passage).getStatusCode().value()).as("clip for %s", body.keySet()).isEqualTo(404);
			assertThat(hasClip(reader, passage)).isFalse();
		}
	}

	@Test
	void clipFollowsVisibility() throws IOException {
		RestClient writer = SignedIn.client(port, "clip4");
		RestClient friend = SignedIn.client(port, "clip5");
		RestClient stranger = SignedIn.client(port, "clip6");
		writer.post().uri("/api/friends/{handle}/request", "clip5").retrieve().toBodilessEntity();
		friend.post().uri("/api/friends/{handle}/accept", "clip4").retrieve().toBodilessEntity();
		long passage = save(writer, "clip4", photo(800, 600), ONE_LINE);

		assertThat(clip(friend, passage).getStatusCode().value()).isEqualTo(200);
		assertThat(clip(stranger, passage).getStatusCode().value()).isEqualTo(404);
		writer.put().uri("/api/feed/passages/{id}/hidden", passage).contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("hidden", true)).retrieve().toBodilessEntity();
		assertThat(clip(friend, passage).getStatusCode().value()).isEqualTo(404);
		assertThat(clip(writer, passage).getStatusCode().value()).isEqualTo(200);
	}

	@Test
	void deletingThePassageDeletesTheClip() throws IOException {
		RestClient reader = SignedIn.client(port, "clip7");
		long passage = save(reader, "clip7", photo(800, 600), ONE_LINE);
		Path file = Path.of(dataDirectory, "passages", passage + ".jpg");
		assertThat(file).exists();

		reader.delete().uri("/api/library/books/{isbn}/passages/{id}", BOOK, passage).retrieve().toBodilessEntity();
		assertThat(file).doesNotExist();
		assertThat(Files.exists(file.getParent())).isTrue();
	}

	private long save(RestClient client, String userId, String photo, List<Map<String, Double>> lines) {
		return post(client, userId, body(photo, lines));
	}

	private long post(RestClient client, String userId, Map<String, Object> body) {
		assertThat(books.find(BOOK)).isPresent();
		library.add(userId, BOOK);
		ResponseEntity<Map<String, Object>> saved = client.post().uri("/api/library/books/{isbn}/passages", BOOK)
				.contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toEntity(OBJECT);
		assertThat(saved.getStatusCode().value()).isEqualTo(201);
		return ((Number) saved.getBody().get("id")).longValue();
	}

	private static Map<String, Object> body(String photo, List<?> lines) {
		Map<String, Object> body = new HashMap<>();
		body.put("page", 12);
		body.put("text", "사진과 함께 저장한 문장.");
		body.put("photo", photo);
		body.put("lines", lines);
		return body;
	}

	private static ResponseEntity<byte[]> clip(RestClient client, long passage) {
		return client.get().uri("/api/feed/passages/{id}/clip", passage).retrieve().toEntity(byte[].class);
	}

	@SuppressWarnings("unchecked")
	private static boolean hasClip(RestClient client, long passage) {
		Map<String, Object> page = client.get().uri("/api/feed").retrieve().body(OBJECT);
		return ((List<Map<String, Object>>) page.get("entries")).stream()
				.filter(entry -> ((Number) entry.get("passageId")).longValue() == passage)
				.map(entry -> (Boolean) entry.get("hasClip")).findFirst().orElseThrow();
	}

	/** A grey page with dark bars for lines, as a phone camera would send it. */
	private static String photo(int width, int height) throws IOException {
		BufferedImage page = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = page.createGraphics();
		g.setColor(new Color(0xEEEAE0));
		g.fillRect(0, 0, width, height);
		g.setColor(Color.DARK_GRAY);
		for (int y = height / 10; y < height; y += height / 12) {
			g.fillRect(width / 10, y, width * 8 / 10, Math.max(2, height / 60));
		}
		g.dispose();
		ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
		ImageIO.write(page, "jpg", jpeg);
		return Base64.getEncoder().encodeToString(jpeg.toByteArray());
	}

}
