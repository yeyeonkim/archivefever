package archivefever.server.feed;

import static org.assertj.core.api.Assertions.assertThat;

import archivefever.server.auth.SignedIn;
import archivefever.server.book.BookService;
import archivefever.server.library.LibraryService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

/** The friend feed over HTTP: stamps, one-line comments and hiding. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class FeedFlowTests {

	private static final ParameterizedTypeReference<Map<String, Object>> OBJECT = new ParameterizedTypeReference<>() {
	};

	private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {
	};

	private static final String BOOK = "9791100000335";

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private BookService books;

	@Autowired
	private LibraryService library;

	@Test
	void friendsCanStampAndChangeOrRemoveTheirStamp() {
		RestClient writer = friendsWith("fa1", "fb1");
		RestClient friend = SignedIn.client(port, "fb1");
		long passage = collect(writer, "fa1", "도장 받을 문장.");

		assertThat(stamp(friend, passage, "WOW")).isEqualTo(204);
		assertThat(stamp(friend, passage, "LAUGH")).isEqualTo(204);
		assertThat(unstamp(friend, passage)).isEqualTo(204);
		assertThat(unstamp(friend, passage)).as("nothing left to remove").isEqualTo(204);
		assertThat(stamp(writer, passage, "INK_HEART")).as("on one's own sentence").isEqualTo(204);
	}

	@Test
	void strangersCannotStamp() {
		RestClient writer = SignedIn.client(port, "fa2");
		RestClient stranger = SignedIn.client(port, "fc2");
		long passage = collect(writer, "fa2", "남은 못 보는 문장.");

		assertThat(stamp(stranger, passage, "WOW")).isEqualTo(404);
		assertThat(unstamp(stranger, passage)).isEqualTo(404);
		assertThat(stamp(stranger, 987654321L, "WOW")).isEqualTo(404);
	}

	@Test
	void unknownStampKindIsRefused() {
		RestClient writer = SignedIn.client(port, "fa3");
		long passage = collect(writer, "fa3", "문장.");

		assertThat(stamp(writer, passage, "LOVE")).isEqualTo(400);
		assertThat(writer.put().uri("/api/feed/passages/{id}/stamp", passage).contentType(MediaType.APPLICATION_JSON)
				.body("{}").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(400);
	}

	@Test
	void friendsCanWriteALineButStrangersCannot() {
		RestClient writer = friendsWith("fa4", "fb4");
		RestClient friend = SignedIn.client(port, "fb4");
		RestClient stranger = SignedIn.client(port, "fc4");
		long passage = collect(writer, "fa4", "댓글 받을 문장.");

		assertThat(comment(friend, passage, "이거 교환독서 하자!")).isEqualTo(204);
		assertThat(comment(friend, passage, "한 번 더.")).as("more than one line each").isEqualTo(204);
		assertThat(comment(writer, passage, "고마워")).as("on one's own sentence").isEqualTo(204);
		assertThat(comment(stranger, passage, "안녕")).isEqualTo(404);
	}

	@Test
	void aCommentIsOneShortLine() {
		RestClient writer = SignedIn.client(port, "fa5");
		long passage = collect(writer, "fa5", "문장.");

		assertThat(comment(writer, passage, "   ")).isEqualTo(400);
		assertThat(comment(writer, passage, "가".repeat(61))).isEqualTo(400);
		assertThat(writer.post().uri("/api/feed/passages/{id}/comments", passage)
				.contentType(MediaType.APPLICATION_JSON).body("{}").retrieve().toBodilessEntity()
				.getStatusCode().value()).isEqualTo(400);
		assertThat(comment(writer, passage, "가".repeat(60))).isEqualTo(204);
		assertThat(comment(writer, passage, "  한\n줄  ")).isEqualTo(204);
	}

	@Test
	void aHiddenPassageIsGoneForFriends() {
		RestClient writer = friendsWith("fa6", "fb6");
		RestClient friend = SignedIn.client(port, "fb6");
		long passage = collect(writer, "fa6", "숨길 문장.");

		assertThat(hide(friend, passage, true)).as("only the writer hides").isEqualTo(404);
		assertThat(hide(writer, passage, true)).isEqualTo(204);
		assertThat(stamp(friend, passage, "WOW")).isEqualTo(404);
		assertThat(comment(friend, passage, "보여?")).isEqualTo(404);
		assertThat(stamp(writer, passage, "WOW")).as("the writer still sees it").isEqualTo(204);

		assertThat(hide(writer, passage, false)).isEqualTo(204);
		assertThat(stamp(friend, passage, "WOW")).as("shared again").isEqualTo(204);
		assertThat(writer.put().uri("/api/feed/passages/{id}/hidden", passage).contentType(MediaType.APPLICATION_JSON)
				.body("{}").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(400);
	}

	@Test
	void reactionsTellTheWriterOnce() {
		RestClient writer = friendsWith("fa7", "fb7");
		RestClient friend = SignedIn.client(port, "fb7");
		long passage = collect(writer, "fa7", "알림 받을 문장.");

		stamp(friend, passage, "WOW");
		stamp(friend, passage, "LAUGH");
		unstamp(friend, passage);
		comment(friend, passage, "좋다");
		stamp(writer, passage, "INK_HEART");
		comment(writer, passage, "내 글에 내가");

		List<Map<String, Object>> reactions = notifications(writer).stream()
				.filter(notice -> String.valueOf(notice.get("kind")).startsWith("PASSAGE_")).toList();
		assertThat(reactions).extracting(notice -> notice.get("kind"))
				.containsExactly("PASSAGE_COMMENTED", "PASSAGE_STAMPED");
		for (Map<String, Object> notice : reactions) {
			assertThat(((Map<?, ?>) notice.get("from")).get("handle")).isEqualTo("fb7");
			assertThat(((Number) notice.get("passageId")).longValue()).isEqualTo(passage);
			assertThat((String) ((Map<?, ?>) notice.get("book")).get("title")).isNotBlank();
			assertThat(notice.get("state")).isNull();
		}
		assertThat(notifications(friend)).noneMatch(notice -> String.valueOf(notice.get("kind")).startsWith("PASSAGE_"));
	}

	@Test
	void todaysPageShowsWhatTheViewerAndFriendsCollected() {
		RestClient writer = friendsWith("pa1", "pb1");
		RestClient friend = SignedIn.client(port, "pb1");
		long passage = collect(writer, "pa1", "오늘 모은 문장.");
		comment(friend, passage, "  한\n줄  ");

		Map<String, Object> page = page(friend, null);
		assertThat(page.get("date")).isEqualTo(today().toString());
		assertThat(page.get("newer")).isNull();
		assertThat(members(page)).containsExactly("pb1", "pa1");
		assertThat(list(page, "members")).extracting(member -> member.get("wrote")).containsExactly(false, true);

		Map<String, Object> entry = list(page, "entries").get(0);
		assertThat(entry).containsEntry("passageId", (int) passage).containsEntry("text", "오늘 모은 문장.")
				.containsEntry("page", 1).containsEntry("hasClip", false).containsEntry("hidden", false)
				.containsKey("createdAt");
		assertThat(((Map<?, ?>) entry.get("author")).get("handle")).isEqualTo("pa1");
		assertThat((String) ((Map<?, ?>) entry.get("book")).get("title")).isNotBlank();
		assertThat(list(entry, "comments")).extracting(comment -> comment.get("text")).containsExactly("한 줄");
		assertThat(page(writer, today().toString())).isEqualTo(page(writer, null));
	}

	@Test
	void ruleBShowsReactionsOnlyFromPeopleTheViewerKnows() {
		RestClient writer = friendsWith("ra1", "rb1");
		RestClient b = SignedIn.client(port, "rb1");
		RestClient c = befriend(writer, "ra1", "rc1");
		long passage = collect(writer, "ra1", "셋이 보는 문장.");
		comment(b, passage, "b의 한 줄");
		comment(c, passage, "c의 한 줄");
		stamp(b, passage, "WOW");
		stamp(c, passage, "WOW");
		stamp(c, collect(c, "rc1", "c의 문장."), "TEARS");

		assertThat(comments(page(writer, null), passage)).containsExactly("b의 한 줄", "c의 한 줄");
		assertThat(comments(page(b, null), passage)).containsExactly("b의 한 줄");
		assertThat(comments(page(c, null), passage)).containsExactly("c의 한 줄");
		assertThat(stamps(page(writer, null), passage)).containsExactly(Map.of("kind", "WOW", "count", 2, "mine", false));
		assertThat(stamps(page(b, null), passage)).containsExactly(Map.of("kind", "WOW", "count", 1, "mine", true));
		List<Object> authors = list(page(b, null), "entries").stream()
				.map(entry -> (Object) ((Map<?, ?>) entry.get("author")).get("handle")).toList();
		assertThat(authors).as("c is not b's friend").containsOnly("ra1");
	}

	@Test
	void hiddenEntriesShowOnlyToTheirWriter() {
		RestClient writer = friendsWith("ha1", "hb1");
		RestClient friend = SignedIn.client(port, "hb1");
		long passage = collect(writer, "ha1", "숨긴 문장.");
		hide(writer, passage, true);

		assertThat(list(page(writer, null), "entries")).extracting(entry -> entry.get("hidden")).containsExactly(true);
		Map<String, Object> theirs = page(friend, null);
		assertThat(list(theirs, "entries")).isEmpty();
		assertThat(list(theirs, "members")).extracting(member -> member.get("wrote")).containsExactly(false, false);
	}

	@Test
	void endedFriendshipHidesTheirEntriesAndReactions() {
		RestClient writer = friendsWith("ea1", "eb1");
		RestClient friend = SignedIn.client(port, "eb1");
		long mine = collect(writer, "ea1", "내 문장.");
		collect(friend, "eb1", "친구 문장.");
		comment(friend, mine, "친구의 한 줄");
		stamp(friend, mine, "LAUGH");

		assertThat(writer.delete().uri("/api/friends/{handle}", "eb1").retrieve().toBodilessEntity()
				.getStatusCode().value()).isEqualTo(200);

		Map<String, Object> page = page(writer, null);
		assertThat(members(page)).containsExactly("ea1");
		assertThat(list(page, "entries")).extracting(entry -> entry.get("passageId")).containsExactly((int) mine);
		assertThat(comments(page, mine)).isEmpty();
		assertThat(stamps(page, mine)).isEmpty();
	}

	@Test
	void todayAlwaysHasAPageAndTheFutureHasNone() {
		RestClient alone = SignedIn.client(port, "la1");

		Map<String, Object> page = page(alone, null);
		assertThat(page).containsEntry("date", today().toString()).containsEntry("newer", null)
				.containsEntry("older", null);
		assertThat(list(page, "entries")).isEmpty();
		assertThat(members(page)).containsExactly("la1");
		assertThat(alone.get().uri("/api/feed?date={date}", today().plusDays(1)).retrieve().toBodilessEntity()
				.getStatusCode().value()).isEqualTo(400);
		assertThat(alone.get().uri("/api/feed?date=yesterday").retrieve().toBodilessEntity().getStatusCode().value())
				.isEqualTo(400);
	}

	@Test
	void theCalendarCountsWhatTheViewerCanRead() {
		RestClient writer = friendsWith("ca1", "cb1");
		RestClient friend = SignedIn.client(port, "cb1");
		collect(writer, "ca1", "첫 문장.");
		hide(writer, collect(writer, "ca1", "숨긴 문장."), true);
		collect(friend, "cb1", "친구 문장.");
		String month = today().toString().substring(0, 7);

		assertThat(days(writer, "/api/feed/days?month=" + month))
				.containsExactly(Map.of("date", today().toString(), "count", 3));
		assertThat(days(friend, "/api/feed/days?month=" + month))
				.containsExactly(Map.of("date", today().toString(), "count", 2));
		assertThat(days(friend, "/api/feed/days?month=2020-01")).isEmpty();
		assertThat(friend.get().uri("/api/feed/days?month=Dec").retrieve().toBodilessEntity().getStatusCode().value())
				.isEqualTo(400);

		assertThat(days(friend, "/api/feed/recent?limit=4"))
				.containsExactly(Map.of("date", today().toString(), "count", 2));
		assertThat(days(SignedIn.client(port, "cc1"), "/api/feed/recent")).isEmpty();
		assertThat(friend.get().uri("/api/feed/recent?limit=0").retrieve().toBodilessEntity().getStatusCode().value())
				.isEqualTo(400);
	}

	/** Signs both in and makes them friends; returns the first one's client. */
	private RestClient friendsWith(String name, String friend) {
		RestClient client = SignedIn.client(port, name);
		RestClient other = SignedIn.client(port, friend);
		assertThat(client.post().uri("/api/friends/{handle}/request", friend).retrieve().toBodilessEntity()
				.getStatusCode().value()).isEqualTo(200);
		assertThat(other.post().uri("/api/friends/{handle}/accept", name).retrieve().toBodilessEntity()
				.getStatusCode().value()).isEqualTo(200);
		return client;
	}

	/** Makes an already signed-in user friends with another, who is signed in here; returns the other's client. */
	private RestClient befriend(RestClient client, String name, String friend) {
		RestClient other = SignedIn.client(port, friend);
		assertThat(client.post().uri("/api/friends/{handle}/request", friend).retrieve().toBodilessEntity()
				.getStatusCode().value()).isEqualTo(200);
		assertThat(other.post().uri("/api/friends/{handle}/accept", name).retrieve().toBodilessEntity()
				.getStatusCode().value()).isEqualTo(200);
		return other;
	}

	private static LocalDate today() {
		return LocalDate.now(ZoneId.of("Asia/Seoul"));
	}

	/** The feed page of a day, or of today when the date is null. */
	private static Map<String, Object> page(RestClient client, String date) {
		ResponseEntity<Map<String, Object>> page = (date == null ? client.get().uri("/api/feed")
				: client.get().uri("/api/feed?date={date}", date)).retrieve().toEntity(OBJECT);
		assertThat(page.getStatusCode().value()).isEqualTo(200);
		return page.getBody();
	}

	private static List<Map<String, Object>> days(RestClient client, String path) {
		ResponseEntity<List<Map<String, Object>>> days = client.get().uri(path).retrieve().toEntity(LIST);
		assertThat(days.getStatusCode().value()).isEqualTo(200);
		return days.getBody();
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> list(Map<String, Object> body, String field) {
		return (List<Map<String, Object>>) body.get(field);
	}

	private static List<Object> members(Map<String, Object> page) {
		return list(page, "members").stream().map(member -> member.get("handle")).toList();
	}

	private static Map<String, Object> entry(Map<String, Object> page, long passage) {
		return list(page, "entries").stream()
				.filter(entry -> ((Number) entry.get("passageId")).longValue() == passage).findFirst().orElseThrow();
	}

	private static List<Object> comments(Map<String, Object> page, long passage) {
		return list(entry(page, passage), "comments").stream().map(comment -> comment.get("text")).toList();
	}

	private static List<Map<String, Object>> stamps(Map<String, Object> page, long passage) {
		return list(entry(page, passage), "stamps");
	}

	/** Shelves the test book for the user, collects a passage from it and returns its id. */
	private long collect(RestClient client, String userId, String text) {
		assertThat(books.find(BOOK)).isPresent();
		library.add(userId, BOOK);
		ResponseEntity<Map<String, Object>> saved = client.post().uri("/api/library/books/{isbn}/passages", BOOK)
				.contentType(MediaType.APPLICATION_JSON).body(Map.of("page", 1, "text", text))
				.retrieve().toEntity(OBJECT);
		assertThat(saved.getStatusCode().value()).isEqualTo(201);
		return ((Number) saved.getBody().get("id")).longValue();
	}

	private static int stamp(RestClient client, long passage, String kind) {
		return client.put().uri("/api/feed/passages/{id}/stamp", passage).contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("kind", kind)).retrieve().toBodilessEntity().getStatusCode().value();
	}

	private static int comment(RestClient client, long passage, String text) {
		return client.post().uri("/api/feed/passages/{id}/comments", passage).contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("text", text)).retrieve().toBodilessEntity().getStatusCode().value();
	}

	private static List<Map<String, Object>> notifications(RestClient client) {
		return client.get().uri("/api/notifications").retrieve().body(LIST);
	}

	private static int hide(RestClient client, long passage, boolean hidden) {
		return client.put().uri("/api/feed/passages/{id}/hidden", passage).contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("hidden", hidden)).retrieve().toBodilessEntity().getStatusCode().value();
	}

	private static int unstamp(RestClient client, long passage) {
		return client.delete().uri("/api/feed/passages/{id}/stamp", passage).retrieve().toBodilessEntity()
				.getStatusCode().value();
	}

}
