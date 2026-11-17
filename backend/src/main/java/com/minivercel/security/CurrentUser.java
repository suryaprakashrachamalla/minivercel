package com.minivercel.security;

import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;

public final class CurrentUser {

	private CurrentUser() {
	}

	/** The authenticated user's id, taken from the verified token's subject. */
	public static UUID id(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}

}
