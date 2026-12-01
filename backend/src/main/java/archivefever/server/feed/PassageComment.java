package archivefever.server.feed;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/** A line a reader wrote under a passage in the friend feed. */
@Entity
@Table(name = "passage_comment", indexes = @Index(name = "passage_comment_passage", columnList = "passage_id"))
class PassageComment {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "passage_id", nullable = false)
	private Long passageId;

	/** Who wrote it. */
	@Column(name = "user_id", nullable = false, length = 64)
	private String userId;

	@Column(nullable = false, length = FeedService.MAX_COMMENT_LENGTH)
	private String text;

	@Column(nullable = false)
	private Instant createdAt;

	protected PassageComment() {
	}

	PassageComment(long passageId, String userId, String text, Instant createdAt) {
		this.passageId = passageId;
		this.userId = userId;
		this.text = text;
		this.createdAt = createdAt;
	}

	Long id() {
		return id;
	}

	Long passageId() {
		return passageId;
	}

	String userId() {
		return userId;
	}

	String text() {
		return text;
	}

	Instant createdAt() {
		return createdAt;
	}

}
