package archivefever.server.feed;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** The stamp one reader pressed on a passage in the friend feed: one each. */
@Entity
@Table(name = "passage_stamp", uniqueConstraints = @UniqueConstraint(columnNames = { "passage_id", "user_id" }))
class PassageStamp {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "passage_id", nullable = false)
	private Long passageId;

	/** Who pressed it. */
	@Column(name = "user_id", nullable = false, length = 64)
	private String userId;

	// Kept as text, so that a kind added later needs no change to the table.
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, length = 12)
	private FeedService.Stamp kind;

	@Column(nullable = false)
	private Instant createdAt;

	protected PassageStamp() {
	}

	PassageStamp(long passageId, String userId, FeedService.Stamp kind, Instant createdAt) {
		this.passageId = passageId;
		this.userId = userId;
		this.kind = kind;
		this.createdAt = createdAt;
	}

	Long passageId() {
		return passageId;
	}

	String userId() {
		return userId;
	}

	FeedService.Stamp kind() {
		return kind;
	}

	void change(FeedService.Stamp kind) {
		this.kind = kind;
	}

}
