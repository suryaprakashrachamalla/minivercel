package com.minivercel.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;

import com.minivercel.crypto.SecretCipher;
import com.minivercel.github.GithubDtos.GhRepo;
import com.minivercel.github.GithubDtos.GhTokenResponse;
import com.minivercel.github.GithubDtos.GhUser;
import com.minivercel.support.IntegrationTest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.databind.JsonNode;

class GithubIntegrationTest extends IntegrationTest {

	@Autowired
	private GithubAccountRepository accounts;

	@Autowired
	private SecretCipher cipher;

	private static String stateOf(String authorizeUrl) {
		return UriComponentsBuilder.fromUriString(authorizeUrl).build().getQueryParams().getFirst("state");
	}

	private String callback(String code, String state) throws Exception {
		return mvc.perform(get("/api/auth/github/callback").param("code", code).param("state", state))
			.andReturn()
			.getResponse()
			.getHeader("Location");
	}

	private long githubUserId() {
		return randomRepoId();
	}

	@Test
	void connectingStoresAnEncryptedTokenAndNeverReturnsIt() throws Exception {
		TestUser user = register();
		JsonNode connect = call(user, post("/api/github/connect"), 200);
		String authorizeUrl = connect.path("authorizeUrl").asString();
		assertThat(authorizeUrl).startsWith("http://github.test/login/oauth/authorize")
			.contains("client_id=test-client-id");
		String state = stateOf(authorizeUrl);
		assertThat(state).hasSize(64);

		long ghId = githubUserId();
		when(github.exchangeCode("code-1")).thenReturn(new GhTokenResponse("gho_secret_token", "repo,user:email", null,
				null));
		when(github.getUser("gho_secret_token")).thenReturn(new GhUser(ghId, "octo-" + ghId, "Octo"));

		assertThat(callback("code-1", state)).isEqualTo("http://dashboard.test/settings?github=connected");

		GithubAccount account = accounts.findByUserId(user.id()).orElseThrow();
		assertThat(account.getAccessTokenEncrypted()).doesNotContain("gho_secret_token");
		assertThat(cipher.decrypt(account.getAccessTokenEncrypted())).isEqualTo("gho_secret_token");

		JsonNode connection = call(user, get("/api/github/connection"), 200);
		assertThat(connection.path("connected").asBoolean()).isTrue();
		assertThat(connection.path("login").asString()).isEqualTo("octo-" + ghId);
		assertThat(connection.toString()).doesNotContain("gho_secret_token");
	}

	@Test
	void callbackStateIsRequiredAndSingleUse() throws Exception {
		TestUser user = register();
		String state = stateOf(call(user, post("/api/github/connect"), 200).path("authorizeUrl").asString());
		long ghId = githubUserId();
		when(github.exchangeCode("code-2")).thenReturn(new GhTokenResponse("gho_2", "repo", null, null));
		when(github.getUser("gho_2")).thenReturn(new GhUser(ghId, "octo-" + ghId, null));

		assertThat(callback("code-2", "forged-state")).isEqualTo("http://dashboard.test/login?error=github_state");
		assertThat(callback("code-2", state)).endsWith("/settings?github=connected");
		// Replaying the same callback (or state) is refused.
		assertThat(callback("code-2", state)).isEqualTo("http://dashboard.test/login?error=github_state");
	}

	@Test
	void signInWithGithubCreatesAnAccountFromTheVerifiedEmail() throws Exception {
		String location = mvc.perform(get("/api/auth/github")).andReturn().getResponse().getHeader("Location");
		String state = stateOf(location);
		long ghId = githubUserId();
		String email = "gh-" + unique() + "@example.com";
		when(github.exchangeCode("code-3")).thenReturn(new GhTokenResponse("gho_3", "repo", null, null));
		when(github.getUser("gho_3")).thenReturn(new GhUser(ghId, "newbie-" + ghId, "New Bie"));
		when(github.getVerifiedPrimaryEmail("gho_3")).thenReturn(email);

		String redirect = callback("code-3", state);

		// The JWT travels in the URL fragment, which browsers never send to a server.
		assertThat(redirect).startsWith("http://dashboard.test/auth/callback#token=");
		String token = redirect.substring(redirect.indexOf("#token=") + 7);
		JsonNode me = call(get("/api/auth/me").header("Authorization", "Bearer " + token), 200);
		assertThat(me.path("email").asString()).isEqualTo(email);
		assertThat(me.path("hasPassword").asBoolean()).isFalse();
	}

	@Test
	void repositoriesRequireAConnectionButPublicBranchesDoNot() throws Exception {
		TestUser user = register();
		call(user, get("/api/github/repositories"), 409);

		when(github.listBranches(null, "octocat", "hello")).thenReturn(
				List.of(new GithubDtos.GhBranch("main"), new GithubDtos.GhBranch("dev")));
		JsonNode branches = call(user, get("/api/github/repositories/octocat/hello/branches"), 200);
		assertThat(branches.toString()).isEqualTo("[\"main\",\"dev\"]");
	}

	@Test
	void connectedUsersSeeTheirRepositoriesAndCanDisconnect() throws Exception {
		TestUser user = register();
		String state = stateOf(call(user, post("/api/github/connect"), 200).path("authorizeUrl").asString());
		long ghId = githubUserId();
		when(github.exchangeCode("code-4")).thenReturn(new GhTokenResponse("gho_4", "repo", null, null));
		when(github.getUser("gho_4")).thenReturn(new GhUser(ghId, "octo-" + ghId, null));
		callback("code-4", state);
		when(github.listRepositories(eq("gho_4"), anyInt(), anyInt()))
			.thenReturn(List.of(new GhRepo(7L, "site", "octo/site", true, "main", "My site", null)));

		JsonNode repos = call(user, get("/api/github/repositories"), 200);
		assertThat(repos.get(0).path("fullName").asString()).isEqualTo("octo/site");
		assertThat(repos.get(0).path("isPrivate").asBoolean()).isTrue();

		call(user, delete("/api/github/connection"), 204);
		assertThat(accounts.findByUserId(user.id())).isEmpty();
		assertThat(call(user, get("/api/github/connection"), 200).path("connected").asBoolean()).isFalse();
	}

}
