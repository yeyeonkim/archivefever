package archivefever.server.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import archivefever.server.auth.SignedIn;
import archivefever.server.book.BookService;
import archivefever.server.friend.FriendService;
import archivefever.server.library.LibraryService;
import archivefever.server.passage.PassageService;
import archivefever.server.passage.PassageService.DatedPassage;
import archivefever.server.passage.PassagesRemoved;
import archivefever.server.web.ApiError;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.web.client.RestClient;

/** What the friend feed needs from collected passages: hiding, days, and word of deletions. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@RecordApplicationEvents
class FeedDayTests {

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private BookService books;

	@Autowired
	private LibraryService library;

	@Autowired
	private PassageService passages;

	@Autowired
	private FriendService friends;

	@Autowired
	private ApplicationEvents events;

	@Test
	void hidingIsForTheOwnerOnly() {
		String book = shelved("hana1", "9791100000304");
		long id = passages.add("hana1", book, 3, "숨길 문장.").id();
		assertThat(passages.dated(id)).get().extracting(DatedPassage::hidden).isEqualTo(false);

		passages.setHidden("hana1", id, true);
		assertThat(passages.dated(id)).get().extracting(DatedPassage::hidden).isEqualTo(true);

		assertThatThrownBy(() -> passages.setHidden("dool1", id, false)).isInstanceOf(ApiError.class);
		assertThatThrownBy(() -> passages.setHidden("hana1", 987654321L, false)).isInstanceOf(ApiError.class);
		assertThat(passages.dated(id)).get().extracting(DatedPassage::hidden).isEqualTo(true);
	}

	@Test
	void collectedBetweenIsNewestFirstAndHalfOpen() {
		String book = shelved("hana2", "9791100000311");
		shelved("dool2", book);
		Instant before = Instant.now();
		long older = passages.add("hana2", book, 1, "먼저 쓴 문장.").id();
		long newer = passages.add("hana2", book, 2, "나중에 쓴 문장.").id();
		passages.add("dool2", book, 3, "다른 사람 문장.");

		List<DatedPassage> found = passages.collectedBetween(List.of("hana2"), before.minusSeconds(1),
				Instant.now().plusSeconds(1));
		assertThat(found).extracting(DatedPassage::id).containsExactly(newer, older);
		assertThat(found.get(0)).extracting(DatedPassage::userId, DatedPassage::isbn13, DatedPassage::text)
				.containsExactly("hana2", book, "나중에 쓴 문장.");

		Instant createdAt = found.get(1).createdAt();
		assertThat(passages.collectedBetween(List.of("hana2"), createdAt, createdAt.plus(Duration.ofMillis(1))))
				.extracting(DatedPassage::id).contains(older);
		assertThat(passages.collectedBetween(List.of("hana2"), before.minusSeconds(60), createdAt))
				.extracting(DatedPassage::id).doesNotContain(older);
	}

	@Test
	void deletingAPassageAnnouncesIt() {
		String book = shelved("hana3", "9791100000328");
		long deleted = passages.add("hana3", book, 1, "지울 문장.").id();
		passages.delete("hana3", book, deleted);
		assertThat(events.stream(PassagesRemoved.class)).extracting(PassagesRemoved::passageIds)
				.contains(List.of(deleted));

		long leaving = passages.add("hana3", book, 2, "책과 함께 나갈 문장.").id();
		library.remove("hana3", book);
		assertThat(events.stream(PassagesRemoved.class)).extracting(PassagesRemoved::passageIds)
				.contains(List.of(leaving));
	}

	@Test
	void friendIdsAreTheAcceptedOnes() {
		RestClient a = SignedIn.client(port, "hana4");
		RestClient b = SignedIn.client(port, "dool4");
		SignedIn.client(port, "set4");
		a.post().uri("/api/friends/{handle}/request", "dool4").retrieve().toBodilessEntity();
		b.post().uri("/api/friends/{handle}/accept", "hana4").retrieve().toBodilessEntity();
		a.post().uri("/api/friends/{handle}/request", "set4").retrieve().toBodilessEntity();

		assertThat(friends.friendIds("hana4")).containsExactly("dool4");
		assertThat(friends.friendIds("dool4")).containsExactly("hana4");
		assertThat(friends.friendIds("set4")).isEmpty();
	}

	@Test
	void dayOfUsesSeoulTime() {
		assertThat(FeedService.dayOf(Instant.parse("2026-12-01T15:30:00Z"))).isEqualTo(LocalDate.of(2026, 12, 2));
		assertThat(FeedService.dayOf(Instant.parse("2026-12-01T14:59:59Z"))).isEqualTo(LocalDate.of(2026, 12, 1));
	}

	@Test
	void turningPagesSkipsEmptyDaysAndStopsAtToday() {
		LocalDate today = LocalDate.of(2026, 12, 1);
		NavigableSet<LocalDate> days = new TreeSet<>(List.of(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 30)));

		assertThat(FeedService.nearestBefore(days, today)).isEqualTo(LocalDate.of(2026, 11, 30));
		assertThat(FeedService.nearestBefore(days, LocalDate.of(2026, 11, 30))).isEqualTo(LocalDate.of(2026, 11, 28));
		assertThat(FeedService.nearestBefore(days, LocalDate.of(2026, 11, 28))).isNull();
		assertThat(FeedService.nearestAfter(days, LocalDate.of(2026, 11, 28), today)).isEqualTo(LocalDate.of(2026, 11, 30));
		assertThat(FeedService.nearestAfter(days, LocalDate.of(2026, 11, 30), today)).as("today always has a page")
				.isEqualTo(today);
		assertThat(FeedService.nearestAfter(days, today, today)).isNull();
		assertThat(FeedService.nearestAfter(new TreeSet<>(), LocalDate.of(2026, 11, 29), today)).isEqualTo(today);
	}

	/** Puts a stub book on a user's shelf, as a confirmed scan would. */
	private String shelved(String userId, String isbn) {
		assertThat(books.find(isbn)).isPresent();
		library.add(userId, isbn);
		return isbn;
	}

}
