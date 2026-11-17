package com.minivercel.github;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import com.minivercel.auth.AuthService;
import com.minivercel.common.ApiException;
import com.minivercel.config.AppProperties;
import com.minivercel.crypto.SecretCipher;
import com.minivercel.github.GithubDtos.GhTokenResponse;
import com.minivercel.github.GithubDtos.GhUser;
import com.minivercel.user.User;
import com.minivercel.user.UserRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * GitHub OAuth "authorization code" flow, used two ways: signing in with GitHub, and connecting
 * GitHub to an existing account.
 *
 * The {@code state} parameter is the CSRF defence. We generate an unguessable value, remember
 * it in Redis, and only accept a callback that returns the same value. Without it, an attacker
 * could trick a logged-in victim into linking the attacker's GitHub account.
 */
@Service
public class GithubOAuthService {

	private static final Logger log = LoggerFactory.getLogger(GithubOAuthService.class);

	private static final String STATE_PREFIX = "mv:oauth:state:";

	private static final Duration STATE_TTL = Duration.ofMinutes(10);

	private static final String SCOPES = "repo user:email";

	private static final String LOGIN = "login";

	private final AppProperties properties;

	private final StringRedisTemplate redis;

	private final GithubClient github;

	private final GithubAccountRepository accounts;

	private final UserRepository users;

	private final SecretCipher cipher;

	private final AuthService authService;

	private final SecureRandom random = new SecureRandom();

	public GithubOAuthService(AppProperties properties, StringRedisTemplate redis, GithubClient github,
			GithubAccountRepository accounts, UserRepository users, SecretCipher cipher, AuthService authService) {
		this.properties = properties;
		this.redis = redis;
		this.github = github;
		this.accounts = accounts;
		this.users = users;
		this.cipher = cipher;
		this.authService = authService;
	}

	public String loginUrl() {
		return authorizeUrl(LOGIN);
	}

	public String connectUrl(UUID userId) {
		return authorizeUrl(userId.toString());
	}

	private String authorizeUrl(String intent) {
		if (!properties.github().oauthConfigured()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
					"GitHub OAuth is not configured on this server (GITHUB_CLIENT_ID / GITHUB_CLIENT_SECRET)");
		}
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String state = HexFormat.of().formatHex(bytes);
		redis.opsForValue().set(STATE_PREFIX + state, intent, STATE_TTL);
		return UriComponentsBuilder.fromUriString(properties.github().oauthBaseUrl() + "/login/oauth/authorize")
			.queryParam("client_id", properties.github().clientId())
			.queryParam("scope", SCOPES)
			.queryParam("state", state)
			.build()
			.encode()
			.toUriString();
	}

	/** Handles GitHub's redirect back to us. Returns the dashboard URL to send the browser to. */
	@Transactional
	public String handleCallback(String code, String state) {
		// getAndDelete makes the state single-use: a replayed callback finds nothing.
		String intent = (state == null) ? null : redis.opsForValue().getAndDelete(STATE_PREFIX + state);
		if (intent == null || code == null) {
			return frontend("/login", "error", "github_state");
		}
		try {
			GhTokenResponse token = github.exchangeCode(code);
			GhUser ghUser = github.getUser(token.accessToken());
			String encrypted = cipher.encrypt(token.accessToken());
			String scopes = token.scope() == null ? "" : token.scope();
			if (LOGIN.equals(intent)) {
				User user = signIn(ghUser, token.accessToken(), encrypted, scopes);
				// The token goes in the URL fragment, which browsers never send to any server.
				return properties.frontendUrl() + "/auth/callback#token=" + authService.tokenFor(user).accessToken();
			}
			return connect(UUID.fromString(intent), ghUser, encrypted, scopes);
		}
		catch (ApiException ex) {
			log.warn("GitHub OAuth callback failed: {}", ex.getMessage());
			return frontend(LOGIN.equals(intent) ? "/login" : "/settings", "error", "github_failed");
		}
	}

	private String connect(UUID userId, GhUser ghUser, String encryptedToken, String scopes) {
		Optional<GithubAccount> existing = accounts.findByGithubUserId(ghUser.id());
		if (existing.isPresent() && !existing.get().getUser().getId().equals(userId)) {
			return frontend("/settings", "error", "github_already_linked");
		}
		User user = users.findById(userId).orElse(null);
		if (user == null) {
			return frontend("/login", "error", "github_failed");
		}
		GithubAccount account = accounts.findByUserId(userId).orElse(null);
		if (account != null && account.getGithubUserId() != ghUser.id()) {
			accounts.delete(account);
			accounts.flush();
			account = null;
		}
		if (account == null) {
			accounts.save(new GithubAccount(user, ghUser.id(), ghUser.login(), encryptedToken, scopes));
		}
		else {
			account.refresh(ghUser.login(), encryptedToken, scopes);
		}
		log.info("User {} connected GitHub account {}", userId, ghUser.login());
		return frontend("/settings", "github", "connected");
	}

	private User signIn(GhUser ghUser, String rawToken, String encryptedToken, String scopes) {
		Optional<GithubAccount> linked = accounts.findByGithubUserId(ghUser.id());
		if (linked.isPresent()) {
			linked.get().refresh(ghUser.login(), encryptedToken, scopes);
			return linked.get().getUser();
		}
		// Only a GitHub-verified email may be matched to an existing account; otherwise anyone
		// could claim somebody else's address on GitHub and take over their account here.
		String email = github.getVerifiedPrimaryEmail(rawToken);
		if (email == null) {
			throw ApiException.badRequest("Your GitHub account has no verified primary email");
		}
		User user = users.findByEmail(email.toLowerCase())
			.orElseGet(() -> users.save(new User(email, null, displayName(ghUser))));
		accounts.findByUserId(user.getId()).ifPresent(old -> {
			accounts.delete(old);
			accounts.flush();
		});
		accounts.save(new GithubAccount(user, ghUser.id(), ghUser.login(), encryptedToken, scopes));
		log.info("User {} signed in with GitHub account {}", user.getId(), ghUser.login());
		return user;
	}

	private static String displayName(GhUser ghUser) {
		String name = (ghUser.name() == null || ghUser.name().isBlank()) ? ghUser.login() : ghUser.name();
		return name.length() > 100 ? name.substring(0, 100) : name;
	}

	private String frontend(String path, String key, String value) {
		return properties.frontendUrl() + path + "?" + key + "=" + value;
	}

}
