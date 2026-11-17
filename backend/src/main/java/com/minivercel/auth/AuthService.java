package com.minivercel.auth;

import java.util.Locale;
import java.util.UUID;

import com.minivercel.auth.AuthDtos.AuthResponse;
import com.minivercel.auth.AuthDtos.LoginRequest;
import com.minivercel.auth.AuthDtos.RegisterRequest;
import com.minivercel.auth.AuthDtos.UserResponse;
import com.minivercel.common.ApiException;
import com.minivercel.security.JwtService;
import com.minivercel.security.JwtService.IssuedToken;
import com.minivercel.user.User;
import com.minivercel.user.UserRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	private final UserRepository users;

	private final PasswordEncoder passwordEncoder;

	private final JwtService jwtService;

	/** Compared against when the email is unknown, so both failure paths cost one BCrypt check. */
	private final String dummyHash;

	public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
		this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
	}

	@Transactional
	public AuthResponse register(RegisterRequest request) {
		String email = normalize(request.email());
		if (users.existsByEmail(email)) {
			throw ApiException.conflict("An account with this email already exists");
		}
		User user = users.save(
				new User(email, passwordEncoder.encode(request.password()), request.displayName().trim()));
		log.info("Registered user {}", user.getId());
		return tokenFor(user);
	}

	@Transactional(readOnly = true)
	public AuthResponse login(LoginRequest request) {
		User user = users.findByEmail(normalize(request.email())).orElse(null);
		String hash = (user != null && user.getPasswordHash() != null) ? user.getPasswordHash() : dummyHash;
		boolean matches = passwordEncoder.matches(request.password(), hash);
		if (user == null || user.getPasswordHash() == null || !matches) {
			// Same message for unknown email and wrong password: do not reveal which accounts exist.
			throw ApiException.unauthorized("Invalid email or password");
		}
		return tokenFor(user);
	}

	@Transactional(readOnly = true)
	public UserResponse me(UUID userId) {
		return UserResponse.of(requireUser(userId));
	}

	public AuthResponse tokenFor(User user) {
		IssuedToken issued = jwtService.issue(user);
		return new AuthResponse(issued.token(), "Bearer", issued.expiresAt(), UserResponse.of(user));
	}

	public User requireUser(UUID userId) {
		return users.findById(userId).orElseThrow(() -> ApiException.unauthorized("Account no longer exists"));
	}

	private static String normalize(String email) {
		return email.trim().toLowerCase(Locale.ROOT);
	}

}
