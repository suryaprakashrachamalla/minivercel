package com.minivercel.hosting;

import java.util.Optional;

import com.minivercel.analytics.AnalyticsService;
import com.minivercel.analytics.AnalyticsService.Hit;
import com.minivercel.deployment.HostRoute;
import com.minivercel.hosting.ProtectionService.LoginResult;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Called by Nginx, never by browsers directly (Nginx does not route /internal publicly).
 *
 * <ul>
 * <li>{@code resolve}: Nginx's auth_request before serving any deployed file. Answers which
 * artifact serves the hostname, enforces Deployment Protection, and records analytics.</li>
 * <li>{@code login}: the password form on a protected site posts here (through Nginx, on the
 * site's own hostname, so the cookie is set for that hostname only).</li>
 * </ul>
 */
@RestController
@Hidden
public class HostingController {

	public static final String ARTIFACT_HEADER = "X-Artifact-Key";

	private final HostingService hostingService;

	private final ProtectionService protection;

	private final AnalyticsService analytics;

	public HostingController(HostingService hostingService, ProtectionService protection,
			AnalyticsService analytics) {
		this.hostingService = hostingService;
		this.protection = protection;
		this.analytics = analytics;
	}

	@GetMapping("/internal/hosting/resolve")
	ResponseEntity<Void> resolve(@RequestHeader(name = "X-Site-Host", required = false) String host,
			@RequestHeader(name = "X-Original-URI", required = false) String uri,
			@RequestHeader(name = "X-Real-IP", required = false) String clientIp,
			@RequestHeader(name = HttpHeaders.COOKIE, required = false) String cookies,
			@RequestHeader(name = HttpHeaders.REFERER, required = false) String referrer,
			@RequestHeader(name = HttpHeaders.USER_AGENT, required = false) String userAgent) {
		Optional<HostRoute> route = hostingService.resolve(host);
		if (route.isEmpty()) {
			// auth_request only understands 2xx / 401 / 403; Nginx turns this 403 into a 404 page.
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		if (!protection.allows(route.get(), cookies)) {
			// Nginx answers 401 with the password page.
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		analytics.recordAsync(new Hit(route.get().projectId(), host, uri, referrer, clientIp, userAgent));
		return ResponseEntity.noContent().header(ARTIFACT_HEADER, route.get().artifactKey()).build();
	}

	/** Form post from the password page. Always redirects back, with a cookie on success. */
	@PostMapping("/internal/hosting/login")
	ResponseEntity<Void> login(@RequestHeader(name = "X-Site-Host", required = false) String host,
			@RequestHeader(name = "X-Real-IP", required = false) String clientIp,
			@RequestHeader(name = "X-Forwarded-Proto", required = false) String scheme,
			@RequestParam(required = false) String password, @RequestParam(required = false) String next) {
		String target = safeNext(next);
		Optional<HostRoute> route = hostingService.resolve(host);
		if (route.isEmpty()) {
			return redirect(target, null);
		}
		LoginResult result = protection.login(route.get(), password, clientIp == null ? "unknown" : clientIp);
		boolean secure = "https".equalsIgnoreCase(scheme);
		if (result == LoginResult.OK) {
			ResponseCookie cookie = ResponseCookie.from(ProtectionService.COOKIE, protection.issue(route.get()))
				.path("/")
				.httpOnly(true)
				.secure(secure)
				.sameSite("Lax")
				.maxAge(ProtectionService.LIFETIME)
				.build();
			return redirect(target, cookie);
		}
		// Short-lived, readable by the password page so it can explain what went wrong.
		String reason = result == LoginResult.TOO_MANY_ATTEMPTS ? "locked" : "wrong";
		ResponseCookie error = ResponseCookie.from("_mv_error", reason).path("/").maxAge(30).sameSite("Lax").build();
		return redirect(target, error);
	}

	/** Only same-site paths: "/docs?x=1" is fine, "//evil.com" or "https://..." becomes "/". */
	static String safeNext(String next) {
		if (next == null || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/\\")
				|| next.length() > 1000 || next.chars().anyMatch(Character::isISOControl)) {
			return "/";
		}
		return next;
	}

	private static ResponseEntity<Void> redirect(String target, ResponseCookie cookie) {
		ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.SEE_OTHER)
			.header(HttpHeaders.LOCATION, target)
			.header(HttpHeaders.CACHE_CONTROL, "no-store");
		if (cookie != null) {
			response.header(HttpHeaders.SET_COOKIE, cookie.toString());
		}
		return response.build();
	}

}
