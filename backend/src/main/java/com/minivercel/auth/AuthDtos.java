package com.minivercel.auth;

import java.time.Instant;
import java.util.UUID;

import com.minivercel.user.User;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

	private AuthDtos() {
	}

	public record RegisterRequest(
			@NotBlank @Email @Size(max = 255) String email,
			// BCrypt only reads the first 72 bytes, so longer passwords would be silently truncated.
			@NotBlank @Size(min = 8, max = 72, message = "must be between 8 and 72 characters") String password,
			@NotBlank @Size(max = 100) String displayName) {
	}

	public record LoginRequest(@NotBlank String email, @NotBlank String password) {
	}

	public record UserResponse(UUID id, String email, String displayName, String role, boolean hasPassword,
			Instant createdAt) {

		public static UserResponse of(User user) {
			return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole().name(),
					user.getPasswordHash() != null, user.getCreatedAt());
		}
	}

	public record AuthResponse(String accessToken, String tokenType, Instant expiresAt, UserResponse user) {
	}

}
