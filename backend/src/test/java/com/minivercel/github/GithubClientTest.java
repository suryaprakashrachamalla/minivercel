package com.minivercel.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;

import com.minivercel.common.ApiException;
import com.minivercel.config.AppProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** The GitHub REST client against a mock HTTP server: requests sent and errors translated. */
class GithubClientTest {

	private MockRestServiceServer server;

	private GithubClient client;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder();
		server = MockRestServiceServer.bindTo(builder).build();
		AppProperties properties = new AppProperties(new AppProperties.Jwt("x".repeat(32), Duration.ofHours(1)), null,
				"http://dashboard.test", null,
				new AppProperties.Github("id", "secret", "https://api.github.test", "https://github.test",
						"https://github.test"),
				null, null, null, null);
		client = new GithubClient(builder, properties);
	}

	@Test
	void sendsTheUsersTokenAndParsesTheRepository() {
		server.expect(requestTo("https://api.github.test/repos/octocat/hello"))
			.andExpect(header("Authorization", "Bearer gho_abc"))
			.andExpect(header("X-GitHub-Api-Version", "2022-11-28"))
			.andRespond(withSuccess("""
					{"id":42,"name":"hello","full_name":"octocat/hello","private":false,
					 "default_branch":"trunk","unknown_field":true}""", MediaType.APPLICATION_JSON));

		var repo = client.getRepository("gho_abc", "octocat", "hello");

		assertThat(repo.id()).isEqualTo(42);
		assertThat(repo.fullName()).isEqualTo("octocat/hello");
		assertThat(repo.defaultBranch()).isEqualTo("trunk");
		server.verify();
	}

	@Test
	void anonymousRequestsSendNoAuthorizationHeader() {
		server.expect(requestTo("https://api.github.test/repos/octocat/hello/branches?per_page=100"))
			.andExpect(headerDoesNotExist("Authorization"))
			.andRespond(withSuccess("[{\"name\":\"main\"}]", MediaType.APPLICATION_JSON));

		assertThat(client.listBranches(null, "octocat", "hello")).extracting(GithubDtos.GhBranch::name)
			.containsExactly("main");
	}

	@Test
	void missingFileIsNull() {
		server.expect(requestTo("https://api.github.test/repos/octocat/hello/contents/package.json?ref=main"))
			.andRespond(withStatus(HttpStatus.NOT_FOUND));

		assertThat(client.getFile(null, "octocat", "hello", "package.json", "main")).isNull();
	}

	@Test
	void errorsAreTranslatedForTheUser() {
		server.expect(requestTo("https://api.github.test/user")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
		assertThatThrownBy(() -> client.getUser("revoked")).isInstanceOf(ApiException.class)
			.extracting(ex -> ((ApiException) ex).getStatus())
			.isEqualTo(HttpStatus.CONFLICT);

		server.reset();
		server.expect(requestTo("https://api.github.test/repos/octocat/private"))
			.andRespond(withStatus(HttpStatus.NOT_FOUND));
		assertThatThrownBy(() -> client.getRepository(null, "octocat", "private"))
			.extracting(ex -> ((ApiException) ex).getStatus())
			.isEqualTo(HttpStatus.NOT_FOUND);

		server.reset();
		server.expect(requestTo("https://api.github.test/user")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
		assertThatThrownBy(() -> client.getUser("t")).extracting(ex -> ((ApiException) ex).getStatus())
			.isEqualTo(HttpStatus.BAD_GATEWAY);
	}

	@Test
	void createsAPushWebhookWithTheSecret() {
		server.expect(requestTo("https://api.github.test/repos/octocat/hello/hooks"))
			.andExpect(method(HttpMethod.POST))
			.andExpect(content().json("""
					{"name":"web","active":true,"events":["push"],
					 "config":{"url":"https://mv.example/api/webhooks/github","content_type":"json",
					           "secret":"s3cret","insecure_ssl":"0"}}"""))
			.andRespond(withSuccess("{\"id\":991}", MediaType.APPLICATION_JSON));

		assertThat(client.createPushWebhook("gho", "octocat", "hello", "https://mv.example/api/webhooks/github",
				"s3cret")).isEqualTo(991);
	}

	@Test
	void rejectedOauthCodeIsABadRequest() {
		server.expect(requestTo("https://github.test/login/oauth/access_token"))
			.andRespond(withSuccess("{\"error\":\"bad_verification_code\"}", MediaType.APPLICATION_JSON));

		assertThatThrownBy(() -> client.exchangeCode("expired")).extracting(ex -> ((ApiException) ex).getStatus())
			.isEqualTo(HttpStatus.BAD_REQUEST);
	}

}
