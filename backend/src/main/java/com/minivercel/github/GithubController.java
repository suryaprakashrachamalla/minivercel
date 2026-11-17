package com.minivercel.github;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import com.minivercel.common.ApiException;
import com.minivercel.config.AppProperties;
import com.minivercel.github.GithubDtos.AuthorizeUrlResponse;
import com.minivercel.github.GithubDtos.ConnectionResponse;
import com.minivercel.github.GithubDtos.GhBranch;
import com.minivercel.github.GithubDtos.RepositoryResponse;
import com.minivercel.project.BuildInputs;
import com.minivercel.project.ProjectService;
import com.minivercel.security.CurrentUser;

import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "GitHub")
public class GithubController {

	private final GithubOAuthService oauthService;

	private final GithubAccountService accountService;

	private final GithubClient github;

	private final ProjectService projectService;

	private final AppProperties properties;

	public GithubController(GithubOAuthService oauthService, GithubAccountService accountService,
			GithubClient github, ProjectService projectService, AppProperties properties) {
		this.oauthService = oauthService;
		this.accountService = accountService;
		this.github = github;
		this.projectService = projectService;
		this.properties = properties;
	}

	/** Sign in (or sign up) with GitHub: a plain browser navigation, so it answers with a redirect. */
	@GetMapping("/api/auth/github")
	ResponseEntity<Void> login() {
		return redirect(oauthService.loginUrl());
	}

	@GetMapping("/api/auth/github/callback")
	ResponseEntity<Void> callback(@RequestParam(required = false) String code,
			@RequestParam(required = false) String state) {
		return redirect(oauthService.handleCallback(code, state));
	}

	/** Connect GitHub to the signed-in account. Returns the URL for the browser to visit. */
	@PostMapping("/api/github/connect")
	AuthorizeUrlResponse connect(@AuthenticationPrincipal Jwt jwt) {
		return new AuthorizeUrlResponse(oauthService.connectUrl(CurrentUser.id(jwt)));
	}

	@GetMapping("/api/github/connection")
	ConnectionResponse connection(@AuthenticationPrincipal Jwt jwt) {
		boolean configured = properties.github().oauthConfigured();
		return accountService.find(CurrentUser.id(jwt))
			.map(account -> new ConnectionResponse(configured, true, account.getLogin(), account.getConnectedAt()))
			.orElseGet(() -> new ConnectionResponse(configured, false, null, null));
	}

	@DeleteMapping("/api/github/connection")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void disconnect(@AuthenticationPrincipal Jwt jwt) {
		projectService.disconnectGithub(CurrentUser.id(jwt));
	}

	@GetMapping("/api/github/repositories")
	List<RepositoryResponse> repositories(@AuthenticationPrincipal Jwt jwt,
			@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "30") int perPage) {
		String token = requireToken(CurrentUser.id(jwt));
		int safePage = Math.max(page, 1);
		int safePerPage = Math.min(Math.max(perPage, 1), 100);
		return github.listRepositories(token, safePage, safePerPage).stream().map(RepositoryResponse::of).toList();
	}

	/** Works without a GitHub connection for public repositories. */
	@GetMapping("/api/github/repositories/{owner}/{repo}/branches")
	List<String> branches(@AuthenticationPrincipal Jwt jwt, @PathVariable String owner, @PathVariable String repo) {
		BuildInputs.requireRepoFullName(owner + "/" + repo);
		String token = accountService.tokenFor(CurrentUser.id(jwt)).orElse(null);
		return github.listBranches(token, owner, repo).stream().map(GhBranch::name).toList();
	}

	private String requireToken(UUID userId) {
		return accountService.tokenFor(userId)
			.orElseThrow(() -> ApiException.conflict("Connect your GitHub account first"));
	}

	private static ResponseEntity<Void> redirect(String url) {
		return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build();
	}

}
