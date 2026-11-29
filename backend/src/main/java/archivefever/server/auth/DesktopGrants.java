package archivefever.server.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Hands a Kakao sign-in made in the browser over to the desktop app that started it. The
 * browser is sent back to the app on its own computer's loopback address with a grant,
 * which the app trades for a session of its own. A grant is good once, for a short while,
 * and is kept only in this server's memory: a restart in between means signing in again.
 */
@Component
class DesktopGrants {

	/** Long enough for the app to hear from the browser and ask; the app asks at once. */
	static final Duration TIME_TO_LIVE = Duration.ofMinutes(2);

	private record Grant(String userId, Instant expiresAt) {
	}

	private final Map<String, Grant> grants = new ConcurrentHashMap<>();

	private final SecureRandom random = new SecureRandom();

	/** A new grant for the user, as the random text the app is given. */
	String issue(String userId) {
		Instant now = Instant.now();
		// Grants that were never claimed (the app was closed meanwhile) go when the next is made.
		grants.values().removeIf(grant -> grant.expiresAt().isBefore(now));
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String grant = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		grants.put(grant, new Grant(userId, now.plus(TIME_TO_LIVE)));
		return grant;
	}

	/** The user the grant was made for, if it is still good; either way it cannot be used again. */
	Optional<String> redeem(String grant) {
		if (grant == null || grant.isBlank()) {
			return Optional.empty();
		}
		Grant found = grants.remove(grant);
		return found == null || found.expiresAt().isBefore(Instant.now()) ? Optional.empty() : Optional.of(found.userId());
	}

}
