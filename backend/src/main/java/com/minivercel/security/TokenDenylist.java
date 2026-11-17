package com.minivercel.security;

import java.time.Duration;
import java.time.Instant;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * JWTs are stateless, so "logout" needs somewhere to remember revoked tokens. Each revoked
 * token id lives in Redis only until the token would have expired anyway.
 */
@Component
public class TokenDenylist implements OAuth2TokenValidator<Jwt> {

	private static final String PREFIX = "mv:jwt:revoked:";

	private final StringRedisTemplate redis;

	public TokenDenylist(StringRedisTemplate redis) {
		this.redis = redis;
	}

	public void revoke(Jwt jwt) {
		Instant expiresAt = jwt.getExpiresAt();
		if (jwt.getId() == null || expiresAt == null) {
			return;
		}
		Duration remaining = Duration.between(Instant.now(), expiresAt);
		if (remaining.isPositive()) {
			redis.opsForValue().set(PREFIX + jwt.getId(), "1", remaining);
		}
	}

	@Override
	public OAuth2TokenValidatorResult validate(Jwt jwt) {
		if (jwt.getId() != null && Boolean.TRUE.equals(redis.hasKey(PREFIX + jwt.getId()))) {
			return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token was revoked", null));
		}
		return OAuth2TokenValidatorResult.success();
	}

}
