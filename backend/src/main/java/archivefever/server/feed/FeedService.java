package archivefever.server.feed;

import archivefever.server.book.BookService;
import archivefever.server.friend.FriendService;
import archivefever.server.notification.NotificationService;
import archivefever.server.passage.PassageClips;
import archivefever.server.passage.PassageService;
import archivefever.server.passage.PassageService.DatedPassage;
import archivefever.server.passage.PassagesRemoved;
import archivefever.server.user.UserService;
import archivefever.server.user.UserService.UserView;
import archivefever.server.web.ApiError;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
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

	/** @param handle without the "@" */
	public record Person(String handle, String name) {
	}

	public record Book(String isbn13, String title) {
	}

	/** Someone on the page's member row: the viewer first, then their friends. */
	public record Member(String handle, String name, boolean wrote) {
	}

	/** How many people the viewer knows pressed this stamp, and whether the viewer is one. */
	public record StampCount(Stamp kind, int count, boolean mine) {
	}

	public record Comment(Person author, String text, Instant createdAt) {
	}

	/**
	 * One passage on a page.
	 *
	 * @param page the page of the book; null when the reader left it out
	 * @param hidden whether its writer keeps it from friends; only the writer is shown one that is
	 */
	public record Entry(long passageId, Person author, Book book, Integer page, String text, boolean hasClip,
			boolean hidden, Instant createdAt, List<StampCount> stamps, List<Comment> comments) {
	}

	/**
	 * One day of the feed.
	 *
	 * @param newer the nearest later day with something to read, or today; null on today's page
	 * @param older the nearest earlier day with something to read; null when there is none
	 * @param entries newest first
	 */
	public record Page(LocalDate date, LocalDate newer, LocalDate older, List<Member> members, List<Entry> entries) {
	}

	/** A day of the calendar, or of the recent pages, and how many passages there are to read on it. */
	public record Day(LocalDate date, int count) {
	}

	/** The recent pages list is short; this keeps a request from asking for the whole history. */
	public static final int MAX_RECENT = 10;

	/** A comment is one short line, like a note in the margin. */
	public static final int MAX_COMMENT_LENGTH = 60;

	/** The feed's days start and end at midnight where the readers are. */
	public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	/** How far back the feed looks for the next page to turn to. */
	private static final int DAYS_KEPT_IN_VIEW = 400;

	private final PassageService passages;

	private final FriendService friends;

	private final PassageStampRepository stamps;

	private final PassageCommentRepository comments;

	private final NotificationService notifications;

	private final UserService users;

	private final BookService books;

	private final PassageClips clips;

	FeedService(PassageService passages, FriendService friends, PassageStampRepository stamps,
			PassageCommentRepository comments, NotificationService notifications, UserService users,
			BookService books, PassageClips clips) {
		this.clips = clips;
		this.passages = passages;
		this.friends = friends;
		this.stamps = stamps;
		this.comments = comments;
		this.notifications = notifications;
		this.users = users;
		this.books = books;
	}

	public static LocalDate dayOf(Instant moment) {
		return moment.atZone(ZONE).toLocalDate();
	}

	/** The nearest day before this one with something to read; null when there is none. */
	static LocalDate nearestBefore(NavigableSet<LocalDate> days, LocalDate date) {
		return days.lower(date);
	}

	/** The nearest day after this one with something to read, or today; null from today itself. */
	static LocalDate nearestAfter(NavigableSet<LocalDate> days, LocalDate date, LocalDate today) {
		if (!date.isBefore(today)) {
			return null;
		}
		LocalDate later = days.higher(date);
		return later == null || later.isAfter(today) ? today : later;
	}

	/**
	 * The page of one day as the viewer sees it (rule B).
	 *
	 * @param date null for today
	 */
	@Transactional(readOnly = true)
	public Page page(String viewer, LocalDate date) {
		LocalDate today = dayOf(Instant.now());
		LocalDate day = date == null ? today : date;
		if (day.isAfter(today)) {
			throw ApiError.badRequest("FUTURE_DATE");
		}
		List<String> circle = circle(viewer);
		List<DatedPassage> seen = visibleSince(viewer, circle, today.minusDays(DAYS_KEPT_IN_VIEW), today);
		NavigableSet<LocalDate> days = seen.stream().map(passage -> dayOf(passage.createdAt()))
				.collect(Collectors.toCollection(TreeSet::new));
		List<DatedPassage> ofDay = seen.stream().filter(passage -> dayOf(passage.createdAt()).equals(day)).toList();
		if (day.isBefore(today.minusDays(DAYS_KEPT_IN_VIEW))) {
			ofDay = visibleSince(viewer, circle, day, day);
		}
		Map<String, UserView> people = users.byId(circle);
		Set<String> wrote = ofDay.stream().map(DatedPassage::userId).collect(Collectors.toSet());
		List<Member> members = circle.stream().filter(people::containsKey)
				.map(id -> new Member(people.get(id).handle(), people.get(id).nickname(), wrote.contains(id)))
				.toList();
		return new Page(day, nearestAfter(days, day, today), nearestBefore(days, day), members,
				entries(viewer, new HashSet<>(circle), ofDay, people));
	}

	/** The days of a month with something for the viewer to read, in order, with how much. */
	@Transactional(readOnly = true)
	public List<Day> days(String viewer, YearMonth month) {
		return counted(visibleSince(viewer, circle(viewer), month.atDay(1), month.atEndOfMonth()), false);
	}

	/** The latest days with something for the viewer to read, newest first. */
	@Transactional(readOnly = true)
	public List<Day> recent(String viewer, int limit) {
		if (limit < 1 || limit > MAX_RECENT) {
			throw ApiError.badRequest("INVALID_LIMIT");
		}
		LocalDate today = dayOf(Instant.now());
		return counted(visibleSince(viewer, circle(viewer), today.minusDays(DAYS_KEPT_IN_VIEW), today), true)
				.stream().limit(limit).toList();
	}

	private static List<Day> counted(List<DatedPassage> seen, boolean newestFirst) {
		TreeMap<LocalDate, Integer> counts = new TreeMap<>();
		seen.forEach(passage -> counts.merge(dayOf(passage.createdAt()), 1, Integer::sum));
		return (newestFirst ? counts.descendingMap() : counts).entrySet().stream()
				.map(day -> new Day(day.getKey(), day.getValue())).toList();
	}

	/** The viewer, then their friends in the order they became friends. */
	private List<String> circle(String viewer) {
		List<String> ids = friends.friendIds(viewer);
		Map<String, String> idByHandle = users.byId(ids).values().stream()
				.collect(Collectors.toMap(UserView::handle, UserView::id));
		List<String> circle = new ArrayList<>();
		circle.add(viewer);
		friends.friends(viewer).stream().map(person -> idByHandle.get(person.handle())).filter(Objects::nonNull)
				.forEach(circle::add);
		return circle;
	}

	/** What the viewer may see of what the circle collected from the start of one day to the end of another, newest first. */
	private List<DatedPassage> visibleSince(String viewer, List<String> circle, LocalDate first, LocalDate last) {
		return passages.collectedBetween(circle, first.atStartOfDay(ZONE).toInstant(),
				last.plusDays(1).atStartOfDay(ZONE).toInstant()).stream()
				.filter(passage -> passage.userId().equals(viewer) || !passage.hidden())
				.toList();
	}

	private List<Entry> entries(String viewer, Set<String> circle, List<DatedPassage> shown,
			Map<String, UserView> people) {
		List<Long> ids = shown.stream().map(DatedPassage::id).toList();
		if (ids.isEmpty()) {
			return List.of();
		}
		// Rule B: the passages shown are all by the circle, so a reaction from inside it is one the viewer may see.
		Map<Long, List<PassageStamp>> stampsOn = stamps.findByPassageIdIn(ids).stream()
				.filter(stamp -> circle.contains(stamp.userId()))
				.collect(Collectors.groupingBy(PassageStamp::passageId));
		Map<Long, List<PassageComment>> commentsOn = comments.findByPassageIdIn(ids).stream()
				.filter(comment -> circle.contains(comment.userId()))
				.sorted(Comparator.comparing(PassageComment::createdAt).thenComparing(PassageComment::id))
				.collect(Collectors.groupingBy(PassageComment::passageId));
		Map<String, String> titles = new HashMap<>();
		return shown.stream().filter(passage -> people.containsKey(passage.userId())).map(passage -> new Entry(
				passage.id(), person(people.get(passage.userId())),
				new Book(passage.isbn13(), titles.computeIfAbsent(passage.isbn13(),
						isbn -> books.cached(isbn).map(archivefever.server.book.Book::title).orElse(""))),
				passage.page(), passage.text(), passage.hasClip(), passage.hidden(), passage.createdAt(),
				counts(viewer, stampsOn.getOrDefault(passage.id(), List.of())),
				commentsOn.getOrDefault(passage.id(), List.of()).stream()
						.filter(comment -> people.containsKey(comment.userId()))
						.map(comment -> new Comment(person(people.get(comment.userId())), comment.text(),
								comment.createdAt()))
						.toList()))
				.toList();
	}

	private static List<StampCount> counts(String viewer, List<PassageStamp> pressed) {
		Map<Stamp, List<PassageStamp>> byKind = new EnumMap<>(Stamp.class);
		pressed.forEach(stamp -> byKind.computeIfAbsent(stamp.kind(), kind -> new ArrayList<>()).add(stamp));
		return byKind.entrySet().stream().map(kind -> new StampCount(kind.getKey(), kind.getValue().size(),
				kind.getValue().stream().anyMatch(stamp -> stamp.userId().equals(viewer)))).toList();
	}

	private static Person person(UserView user) {
		return new Person(user.handle(), user.nickname());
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

	/** The picture of the lines picked for a passage the viewer can see; to anyone else there is none. */
	public byte[] clip(String viewer, long passageId) {
		DatedPassage passage = visible(viewer, passageId);
		return clips.read(passage.id()).orElseThrow(() -> ApiError.notFound("CLIP_NOT_FOUND"));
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
