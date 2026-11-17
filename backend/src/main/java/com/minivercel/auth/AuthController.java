package com.minivercel.auth;

import com.minivercel.auth.AuthDtos.AuthResponse;
import com.minivercel.auth.AuthDtos.LoginRequest;
import com.minivercel.auth.AuthDtos.RegisterRequest;
import com.minivercel.auth.AuthDtos.UserResponse;
import com.minivercel.security.CurrentUser;
import com.minivercel.security.TokenDenylist;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication")
public class AuthController {

	private final AuthService authService;

	private final TokenDenylist denylist;

	public AuthController(AuthService authService, TokenDenylist denylist) {
		this.authService = authService;
		this.denylist = denylist;
	}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	AuthResponse register(@Valid @RequestBody RegisterRequest request) {
		return authService.register(request);
	}

	@PostMapping("/login")
	AuthResponse login(@Valid @RequestBody LoginRequest request) {
		return authService.login(request);
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void logout(@AuthenticationPrincipal Jwt jwt) {
		denylist.revoke(jwt);
	}

	@GetMapping("/me")
	UserResponse me(@AuthenticationPrincipal Jwt jwt) {
		return authService.me(CurrentUser.id(jwt));
	}

}
