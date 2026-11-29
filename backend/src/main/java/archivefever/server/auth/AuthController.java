package archivefever.server.auth;

import archivefever.server.user.CurrentUser;
import archivefever.server.user.UserService;
import archivefever.server.user.UserService.UserView;
import archivefever.server.web.ApiError;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Signing in and out. A sign-in ends with the session cookie being set; from then on the
 * browser sends it with every request and {@link SessionFilter} recognises the user.
 * <p>
 * The desktop app signs in with Kakao through the computer's browser: it starts the sign-in
 * naming a port it listens on, on its own computer only, and the browser is sent back there
 * with a grant instead of being signed in itself. The app trades the grant for its own
 * session ({@link DesktopGrants}). Since the grant goes to the computer the person signed in
 * on, a sign-in link someone else started gives them nothing.
 */
@RestController
class AuthController {

	/** What the sign-in page should offer. */
	record Options(boolean kakao, boolean development) {
	}

	record DevelopmentSignIn(String name) {
	}

	/** @param grant what the browser brought back to the desktop app */
	record DesktopClaim(String grant) {
	}

	/**
	 * Where the browser goes back to when a desktop app started the sign-in.
	 *
	 * @param port the app's port on its own computer's loopback address
	 * @param nonce the app's word for this attempt, so that it knows the answer is to it
	 */
	private record DesktopReturn(int port, String nonce) {

		URI with(String name, String value) {
			return UriComponentsBuilder.fromUriString("http://127.0.0.1:" + port + "/signed-in")
					.queryParam(name, value).queryParam("nonce", nonce).build().encode().toUri();
		}

		String cookieValue() {
			return port + "." + nonce;
		}

		/** @return null unless the text is a port the app may listen on and a well-formed nonce */
		static DesktopReturn of(String port, String nonce) {
			if (port == null || nonce == null || !port.matches("\\d{4,5}") || !NONCE.matcher(nonce).matches()) {
				return null;
			}
			int number = Integer.parseInt(port);
			return number < 1024 || number > 65535 ? null : new DesktopReturn(number, nonce);
		}

		static DesktopReturn ofCookie(String value) {
			int dot = value == null ? -1 : value.indexOf('.');
			return dot < 0 ? null : of(value.substring(0, dot), value.substring(dot + 1));
		}

	}

	private static final Logger log = LoggerFactory.getLogger(AuthController.class);

	/** Remembers, across the trip to Kakao and back, which sign-in attempt the answer belongs to. */
	private static final String STATE_COOKIE = "AF_KAKAO_STATE";

	/** Remembers, across the same trip, that a desktop app started it and where it waits. */
	private static final String DESKTOP_COOKIE = "AF_KAKAO_DESKTOP";

	private static final Pattern NONCE = Pattern.compile("[A-Za-z0-9_-]{16,64}");

	private static final String KAKAO_PATH = "/auth/kakao";

	private static final Duration SIGN_IN_TIME = Duration.ofMinutes(10);

	private final KakaoClient kakao;

	private final UserService users;

	private final SessionService sessions;

	private final DesktopGrants desktopGrants;

	private final CurrentUser currentUser;

	private final boolean developmentSignIn;

	/** @param developmentSetting "true" or "false"; left blank, signing in by name is offered only while there is no Kakao key */
	AuthController(KakaoClient kakao, UserService users, SessionService sessions, DesktopGrants desktopGrants,
			CurrentUser currentUser, @Value("${archivefever.auth.dev-login}") String developmentSetting) {
		this.kakao = kakao;
		this.users = users;
		this.sessions = sessions;
		this.desktopGrants = desktopGrants;
		this.currentUser = currentUser;
		this.developmentSignIn = developmentSetting.isBlank() ? !kakao.available()
				: Boolean.parseBoolean(developmentSetting.strip());
	}

	@GetMapping("/api/auth/options")
	Options options() {
		return new Options(kakao.available(), developmentSignIn);
	}

	/** The signed-in user. Without a session the filter has already answered 401. */
	@GetMapping("/api/me")
	ResponseEntity<UserView> me() {
		return users.find(currentUser.id()).map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
	}

	@PostMapping("/api/auth/dev")
	ResponseEntity<UserView> signInForDevelopment(HttpServletRequest request, @RequestBody DevelopmentSignIn signIn) {
		if (!developmentSignIn) {
			return ResponseEntity.notFound().build();
		}
		UserView user = users.signInForDevelopment(signIn.name());
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE, sessionCookie(request, sessions.start(user.id()))).body(user);
	}

	/** The desktop app trades the grant its sign-in in the browser ended with for a session of its own. */
	@PostMapping("/api/auth/desktop")
	ResponseEntity<UserView> claimDesktopSignIn(HttpServletRequest request, @RequestBody DesktopClaim claim) {
		UserView user = desktopGrants.redeem(claim.grant()).flatMap(users::find)
				.orElseThrow(() -> ApiError.badRequest("GRANT_INVALID"));
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE, sessionCookie(request, sessions.start(user.id()))).body(user);
	}

	@PostMapping("/api/auth/logout")
	ResponseEntity<Void> signOut(HttpServletRequest request) {
		sessions.end(SessionFilter.token(request));
		return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, expired(SessionFilter.COOKIE, "/")).build();
	}

	/**
	 * Sends the browser to Kakao to sign in.
	 *
	 * @param desktop the port a desktop app waits on for the end of the sign-in; absent when
	 * the sign-in is for the browser itself
	 * @param nonce the desktop app's word for this attempt
	 */
	@GetMapping(KAKAO_PATH + "/login")
	ResponseEntity<Void> kakaoSignIn(HttpServletRequest request, @RequestParam(required = false) String desktop,
			@RequestParam(required = false) String nonce) {
		if (!kakao.available()) {
			return redirect("/?login=unavailable");
		}
		String afterwards;
		if (desktop == null) {
			// For the browser itself: an earlier desktop sign-in left unfinished must not divert it.
			afterwards = expired(DESKTOP_COOKIE, KAKAO_PATH);
		}
		else {
			DesktopReturn app = DesktopReturn.of(desktop, nonce);
			if (app == null) {
				return ResponseEntity.badRequest().build();
			}
			afterwards = ResponseCookie.from(DESKTOP_COOKIE, app.cookieValue())
					.httpOnly(true).path(KAKAO_PATH).maxAge(SIGN_IN_TIME).sameSite("Lax").build().toString();
		}
		String state = UUID.randomUUID().toString();
		ResponseCookie remember = ResponseCookie.from(STATE_COOKIE, state)
				.httpOnly(true).path(KAKAO_PATH).maxAge(SIGN_IN_TIME).sameSite("Lax").build();
		return ResponseEntity.status(HttpStatus.FOUND)
				.header(HttpHeaders.SET_COOKIE, remember.toString())
				.header(HttpHeaders.SET_COOKIE, afterwards)
				.location(URI.create(kakao.authorizeUrl(callbackAddress(request), state)))
				.build();
	}

	/** Where Kakao sends the browser back to, with a code if the person signed in and agreed. */
	@GetMapping(KAKAO_PATH + "/callback")
	ResponseEntity<Void> kakaoCallback(HttpServletRequest request,
			@RequestParam(required = false) String code, @RequestParam(required = false) String state,
			@RequestParam(required = false) String error) {
		String expected = cookie(request, STATE_COOKIE);
		DesktopReturn app = DesktopReturn.ofCookie(cookie(request, DESKTOP_COOKIE));
		ResponseEntity.BodyBuilder answer = ResponseEntity.status(HttpStatus.FOUND)
				.header(HttpHeaders.SET_COOKIE, expired(STATE_COOKIE, KAKAO_PATH))
				.header(HttpHeaders.SET_COOKIE, expired(DESKTOP_COOKIE, KAKAO_PATH));
		if (code == null || state == null || expected == null || !same(state, expected)) {
			// Declined at Kakao (error=access_denied), or an answer to a sign-in this browser never started.
			log.info("Kakao sign-in not completed: {}", error == null ? "no code or unknown state" : error);
			return answer.location(failed(app)).build();
		}
		try {
			KakaoClient.Member member = kakao.member(code, callbackAddress(request));
			UserView user = users.signInWithKakao(member.id(), member.nickname());
			if (app != null) {
				// The session is the app's to have, not this browser's: the app trades the grant for it.
				return answer.location(app.with("grant", desktopGrants.issue(user.id()))).build();
			}
			return answer.header(HttpHeaders.SET_COOKIE, sessionCookie(request, sessions.start(user.id())))
					.location(URI.create("/")).build();
		}
		catch (KakaoClient.KakaoException exception) {
			log.warn("Kakao sign-in failed: {}", exception.getMessage());
			return answer.location(failed(app)).build();
		}
	}

	/** Where a sign-in that did not work ends: the sign-in page, or the desktop app that waits for it. */
	private static URI failed(DesktopReturn app) {
		return app == null ? URI.create("/?login=failed") : app.with("error", "failed");
	}

	/**
	 * This server's callback address as the browser reaches it. It must be registered as a
	 * Redirect URI in the Kakao console exactly as it comes out here.
	 */
	private static String callbackAddress(HttpServletRequest request) {
		return ServletUriComponentsBuilder.fromRequestUri(request)
				.replacePath(KAKAO_PATH + "/callback").replaceQuery(null).build().toUriString();
	}

	private String sessionCookie(HttpServletRequest request, String token) {
		// Secure only when the browser came over HTTPS (through a tunnel): on the local
		// network the server is reached over plain HTTP, where a Secure cookie would be dropped.
		return ResponseCookie.from(SessionFilter.COOKIE, token).httpOnly(true).secure(request.isSecure())
				.path("/").maxAge(sessions.timeToLive()).sameSite("Lax").build().toString();
	}

	private static String expired(String name, String path) {
		return ResponseCookie.from(name, "").httpOnly(true).path(path).maxAge(Duration.ZERO).sameSite("Lax").build().toString();
	}

	private static ResponseEntity<Void> redirect(String location) {
		return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(location)).build();
	}

	private static String cookie(HttpServletRequest request, String name) {
		Cookie[] cookies = request.getCookies();
		if (cookies != null) {
			for (Cookie cookie : cookies) {
				if (cookie.getName().equals(name)) {
					return cookie.getValue();
				}
			}
		}
		return null;
	}

	private static boolean same(String a, String b) {
		return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
	}

}
