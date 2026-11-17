package com.minivercel.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Map;

import com.minivercel.support.IntegrationTest;
import com.minivercel.user.UserRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import tools.jackson.databind.JsonNode;

class AuthIntegrationTest extends IntegrationTest {

	@Autowired
	private UserRepository users;

	private JsonNode postJson(String path, Map<String, String> body, int expected) throws Exception {
		return call(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)),
				expected);
	}

	@Test
	void registerReturnsATokenThatAuthenticatesTheUser() throws Exception {
		TestUser user = register();

		JsonNode me = call(user, get("/api/auth/me"), 200);
		assertThat(me.path("email").asString()).isEqualTo(user.email());
		assertThat(me.path("hasPassword").asBoolean()).isTrue();
		assertThat(me.has("passwordHash")).isFalse();
	}

	@Test
	void passwordsAreStoredAsBcryptHashes() throws Exception {
		TestUser user = register();

		String hash = users.findById(user.id()).orElseThrow().getPasswordHash();
		assertThat(hash).startsWith("$2").doesNotContain("correct-horse-battery");
	}

	@Test
	void loginWorksWithTheRightPasswordOnly() throws Exception {
		TestUser user = register();

		JsonNode ok = postJson("/api/auth/login", Map.of("email", user.email(), "password", "correct-horse-battery"),
				200);
		assertThat(ok.path("accessToken").asString()).isNotBlank();

		postJson("/api/auth/login", Map.of("email", user.email(), "password", "wrong-password"), 401);
		postJson("/api/auth/login", Map.of("email", "nobody-" + unique() + "@example.com", "password", "whatever1"),
				401);
	}

	@Test
	void emailIsCaseInsensitiveAndUnique() throws Exception {
		TestUser user = register();

		postJson("/api/auth/register",
				Map.of("email", user.email().toUpperCase(), "password", "another-password", "displayName", "Twin"),
				409);
		postJson("/api/auth/login", Map.of("email", user.email().toUpperCase(), "password", "correct-horse-battery"),
				200);
	}

	@Test
	void registrationIsValidated() throws Exception {
		postJson("/api/auth/register", Map.of("email", "not-an-email", "password", "long-enough-1", "displayName",
				"X"), 400);
		postJson("/api/auth/register",
				Map.of("email", "short-" + unique() + "@example.com", "password", "short", "displayName", "X"), 400);
	}

	@Test
	void protectedEndpointsRejectMissingOrForgedTokens() throws Exception {
		call(get("/api/projects"), 401);
		call(get("/api/projects").header("Authorization", "Bearer not-a-jwt"), 401);

		TestUser user = register();
		String[] parts = user.token().split("\\.");
		String tampered = parts[0] + "." + parts[1] + "." + new StringBuilder(parts[2]).reverse();
		call(get("/api/projects").header("Authorization", "Bearer " + tampered), 401);
	}

	@Test
	void logoutRevokesTheToken() throws Exception {
		TestUser user = register();
		call(user, get("/api/auth/me"), 200);

		call(user, post("/api/auth/logout"), 204);

		call(user, get("/api/auth/me"), 401);
	}

}
