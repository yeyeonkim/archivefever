package archivefever.server.feed;

import archivefever.server.friend.FriendService;
import archivefever.server.notification.NotificationService;
import archivefever.server.passage.PassageService;
import archivefever.server.passage.PassageService.DatedPassage;
import archivefever.server.passage.PassagesRemoved;
import archivefever.server.web.ApiError;
import java.time.Instant;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The friend feed: the passages a reader and their friends collected, shown day by day,
 * and the stamps friends press on them.
 *
 * <p>Who sees what (rule B): a reader sees their own passages and their friends', except
 * those a friend keeps hidden. A reaction shows only when whoever left it is the viewer,
 * one of the viewer's friends, or the passage's writer.
 */
@Service
public class FeedService {

	public enum Stamp {

		INK_HEART, WOW, LAUGH, TEARS, ANGRY

	}

	/** A comment is one short line, like a note in the margin. */
	public static final int MAX_COMMENT_LENGTH = 60;

	private final PassageService passages;

	private final FriendService friends;

	private final PassageStampRepository stamps;

	private final PassageCommentRepository comments;

	private final NotificationService notifications;

	FeedService(PassageService passages, FriendService friends, PassageStampRepository stamps,
			PassageCommentRepository comments, NotificationService notifications) {
		this.passages = passages;
		this.friends = friends;
		this.stamps = stamps;
		this.comments = comments;
		this.notifications = notifications;
	}

	/** Whether the viewer may see the passage, and so react to it. */
	public boolean canSee(String viewer, DatedPassage passage) {
		if (passage.userId().equals(viewer)) {
			return true;
		}
		return !passage.hidden() && friends.areFriends(viewer, passage.userId());
	}

	/** Sets the viewer's stamp on a passage they can see, replacing the one they pressed before. */
	@Transactional
	public void stamp(String viewer, long passageId, String kind) {
		DatedPassage passage = visible(viewer, passageId);
		Stamp chosen = stampKind(kind);
		stamps.findByPassageIdAndUserId(passage.id(), viewer).ifPresentOrElse(stamp -> stamp.change(chosen), () -> {
			stamps.save(new PassageStamp(passage.id(), viewer, chosen, Instant.now()));
			if (!passage.userId().equals(viewer)) {
				notifications.passageStamped(passage.userId(), viewer, passage.id(), passage.isbn13());
			}
		});
	}

	/** Takes the viewer's stamp off a passage they can see; with none there, nothing changes. */
	@Transactional
	public void unstamp(String viewer, long passageId) {
		DatedPassage passage = visible(viewer, passageId);
		stamps.findByPassageIdAndUserId(passage.id(), viewer).ifPresent(stamps::delete);
	}

	/** Writes one line under a passage the viewer can see. Line breaks and runs of spaces become one space. */
	@Transactional
	public void comment(String viewer, long passageId, String text) {
		DatedPassage passage = visible(viewer, passageId);
		String line = text == null ? "" : text.replaceAll("\\s+", " ").strip();
		if (line.isEmpty() || line.length() > MAX_COMMENT_LENGTH) {
			throw ApiError.badRequest("INVALID_COMMENT");
		}
		comments.save(new PassageComment(passage.id(), viewer, line, Instant.now()));
		if (!passage.userId().equals(viewer)) {
			notifications.passageCommented(passage.userId(), viewer, passage.id(), passage.isbn13());
		}
	}

	/** The passages are gone: so are the reactions on them. */
	@EventListener
	@Transactional
	void on(PassagesRemoved removed) {
		stamps.deleteAll(stamps.findByPassageIdIn(removed.passageIds()));
		comments.deleteAll(comments.findByPassageIdIn(removed.passageIds()));
	}

	/** A passage the viewer can see; to anyone else it does not exist. */
	private DatedPassage visible(String viewer, long passageId) {
		return passages.dated(passageId).filter(passage -> canSee(viewer, passage))
				.orElseThrow(() -> ApiError.notFound("PASSAGE_NOT_FOUND"));
	}

	private static Stamp stampKind(String kind) {
		if (kind == null) {
			throw ApiError.badRequest("INVALID_STAMP");
		}
		try {
			return Stamp.valueOf(kind);
		}
		catch (IllegalArgumentException unknown) {
			throw ApiError.badRequest("INVALID_STAMP");
		}
	}

}
