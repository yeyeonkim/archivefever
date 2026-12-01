package archivefever.server.feed;

import archivefever.server.user.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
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

	private final FeedService feed;

	private final CurrentUser user;

	FeedController(FeedService feed, CurrentUser user) {
		this.feed = feed;
		this.user = user;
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

}
