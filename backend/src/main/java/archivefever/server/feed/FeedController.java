package archivefever.server.feed;

import archivefever.server.passage.PassageService;
import archivefever.server.user.CurrentUser;
import archivefever.server.web.ApiError;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.time.format.DateTimeParseException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/feed")
class FeedController {

	/** @param kind one of {@link FeedService.Stamp} */
	record NewStamp(String kind) {
	}

	/** @param text one line, up to {@link FeedService#MAX_COMMENT_LENGTH} characters */
	record NewComment(String text) {
	}

	/** @param hidden true keeps the passage from friends, false shares it again; required */
	record Visibility(Boolean hidden) {
	}

	private final FeedService feed;

	private final PassageService passages;

	private final CurrentUser user;

	FeedController(FeedService feed, PassageService passages, CurrentUser user) {
		this.feed = feed;
		this.passages = passages;
		this.user = user;
	}

	/** The feed page of one day; without a date, today's. */
	@GetMapping
	FeedService.Page page(@RequestParam(required = false) String date) {
		return feed.page(user.id(), date == null ? null : day(date));
	}

	/** The days of a month (YYYY-MM) with something to read, for the calendar. */
	@GetMapping("/days")
	List<FeedService.Day> days(@RequestParam String month) {
		try {
			return feed.days(user.id(), YearMonth.parse(month));
		}
		catch (DateTimeParseException unreadable) {
			throw ApiError.badRequest("INVALID_MONTH");
		}
	}

	/** The latest days with something to read, newest first. */
	@GetMapping("/recent")
	List<FeedService.Day> recent(@RequestParam(defaultValue = "4") int limit) {
		return feed.recent(user.id(), limit);
	}

	/** The picture of the lines picked for a passage, as a JPEG. */
	@GetMapping("/passages/{id}/clip")
	ResponseEntity<byte[]> clip(@PathVariable long id) {
		return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
				// A picture of a passage never changes; only who may see it does.
				.cacheControl(CacheControl.noCache().cachePrivate())
				.body(feed.clip(user.id(), id));
	}

	/** Sets the signed-in user's stamp on a passage, replacing the one they pressed before. */
	@PutMapping("/passages/{id}/stamp")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void stamp(@PathVariable long id, @RequestBody NewStamp stamp) {
		feed.stamp(user.id(), id, stamp.kind());
	}

	@DeleteMapping("/passages/{id}/stamp")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void unstamp(@PathVariable long id) {
		feed.unstamp(user.id(), id);
	}

	@PostMapping("/passages/{id}/comments")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void comment(@PathVariable long id, @RequestBody NewComment comment) {
		feed.comment(user.id(), id, comment.text());
	}

	/** Keeps one of the signed-in user's own passages from their friends, or shares it again. */
	@PutMapping("/passages/{id}/hidden")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void hide(@PathVariable long id, @RequestBody Visibility visibility) {
		if (visibility.hidden() == null) {
			throw ApiError.badRequest("INVALID_VISIBILITY");
		}
		passages.setHidden(user.id(), id, visibility.hidden());
	}

	private static LocalDate day(String date) {
		try {
			return LocalDate.parse(date);
		}
		catch (DateTimeParseException unreadable) {
			throw ApiError.badRequest("INVALID_DATE");
		}
	}

}
