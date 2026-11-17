package com.minivercel.hosting;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.minivercel.config.AppProperties;
import com.minivercel.deployment.HostRoute;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Deployment Protection: a password in front of a project's deployments.
 *
 * After the right password, the visitor gets a cookie for that hostname only, holding the
 * project id and an expiry signed with HMAC-SHA256. The edge checks the signature on every
 * request, so no session is stored, and changing the password does not need to revoke
 * anything: the cookie also binds a fingerprint of the current password hash.
 */
@Service
public class ProtectionService {

	public static final String COOKIE = "_mv_auth";

	public static final Duration LIFETIME = Duration.ofHours(12);

	private static final int MAX_FAILURES = 10;

	private static final Duration FAILURE_WINDOW = Duration.ofMinutes(10);

	private final byte[] key;

	private final PasswordEncoder passwords;

	private final StringRedisTemplate redis;

	public ProtectionService(AppProperties properties, PasswordEncoder passwords, StringRedisTemplate redis) {
		// A separate key from the JWT signer's, derived from the same secret.
		this.key = hmac(properties.jwt().secret().getBytes(StandardCharsets.UTF_8),
				"minivercel-deployment-protection".getBytes(StandardCharsets.UTF_8));
		this.passwords = passwords;
		this.redis = redis;
	}

	public enum LoginResult {
		OK, WRONG_PASSWORD, TOO_MANY_ATTEMPTS, NOT_PROTECTED
	}

	/** Whether this request may see the site. */
	public boolean allows(HostRoute route, String cookieHeader) {
		if (!route.requiresPassword()) {
			return true;
		}
		return cookieValue(cookieHeader).map(value -> verify(value, route)).orElse(false);
	}

	public LoginResult login(HostRoute route, String password, String clientIp) {
		if (!route.requiresPassword()) {
			return LoginResult.NOT_PROTECTED;
		}
		String failures = "mv:protect:fail:" + route.projectId() + ":" + clientIp;
		String count = redis.opsForValue().get(failures);
		if (count != null && Integer.parseInt(count) >= MAX_FAILURES) {
			return LoginResult.TOO_MANY_ATTEMPTS;
		}
		if (password == null || password.length() > 200 || !passwords.matches(password, route.passwordHash())) {
			redis.opsForValue().increment(failures);
			redis.expire(failures, FAILURE_WINDOW);
			return LoginResult.WRONG_PASSWORD;
		}
		redis.delete(failures);
		return LoginResult.OK;
	}

	/** Cookie value: projectId.expiryEpochSeconds.signature (base64url). */
	public String issue(HostRoute route) {
		long expires = Instant.now().plus(LIFETIME).getEpochSecond();
		String payload = route.projectId() + "." + expires;
		return payload + "." + sign(payload, route.passwordHash());
	}

	private boolean verify(String value, HostRoute route) {
		String[] parts = value.split("\\.");
		if (parts.length != 3) {
			return false;
		}
		try {
			if (!UUID.fromString(parts[0]).equals(route.projectId())
					|| Long.parseLong(parts[1]) < Instant.now().getEpochSecond()) {
				return false;
			}
		}
		catch (IllegalArgumentException ex) {
			return false;
		}
		byte[] expected = sign(parts[0] + "." + parts[1], route.passwordHash()).getBytes(StandardCharsets.UTF_8);
		return MessageDigest.isEqual(expected, parts[2].getBytes(StandardCharsets.UTF_8));
	}

	private String sign(String payload, String passwordHash) {
		// Including the hash means a password change invalidates every earlier cookie.
		byte[] mac = hmac(key, (payload + "|" + passwordHash).getBytes(StandardCharsets.UTF_8));
		return Base64.getUrlEncoder().withoutPadding().encodeToString(mac);
	}

	private static Optional<String> cookieValue(String header) {
		if (header == null) {
			return Optional.empty();
		}
		for (String part : header.split(";")) {
			String trimmed = part.trim();
			if (trimmed.startsWith(COOKIE + "=")) {
				return Optional.of(trimmed.substring(COOKIE.length() + 1));
			}
		}
		return Optional.empty();
	}

	private static byte[] hmac(byte[] key, byte[] data) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(key, "HmacSHA256"));
			return mac.doFinal(data);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
