package com.minivercel.github;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.minivercel.common.ApiException;
import com.minivercel.config.AppProperties;
import com.minivercel.github.GithubDtos.GhBranch;
import com.minivercel.github.GithubDtos.GhEmail;
import com.minivercel.github.GithubDtos.GhHook;
import com.minivercel.github.GithubDtos.GhRepo;
import com.minivercel.github.GithubDtos.GhTokenResponse;
import com.minivercel.github.GithubDtos.GhUser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Thin wrapper over the GitHub REST API. Every method takes the caller's token explicitly
 * (null means anonymous, which works for public repositories), so a token can never leak from
 * one user's request into another's.
 */
@Component
public class GithubClient {

	private static final Logger log = LoggerFactory.getLogger(GithubClient.class);

	private static final MediaType RAW = MediaType.parseMediaType("application/vnd.github.raw+json");

	private final RestClient api;

	private final RestClient oauth;

	private final AppProperties.Github config;

	public GithubClient(RestClient.Builder builder, AppProperties properties) {
		this.config = properties.github();
		this.api = builder.clone()
			.baseUrl(config.apiBaseUrl())
			.defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
			.defaultHeader("X-GitHub-Api-Version", "2022-11-28")
			.build();
		this.oauth = builder.clone().baseUrl(config.oauthBaseUrl()).build();
	}

	public GhTokenResponse exchangeCode(String code) {
		GhTokenResponse response = call(() -> oauth.post()
			.uri("/login/oauth/access_token")
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("client_id", config.clientId(), "client_secret", config.clientSecret(), "code", code))
			.retrieve()
			.body(GhTokenResponse.class));
		if (response == null || response.accessToken() == null) {
			throw ApiException.badRequest("GitHub rejected the authorization code");
		}
		return response;
	}

	public GhUser getUser(String token) {
		return call(() -> authorized(api.get().uri("/user"), token).retrieve().body(GhUser.class));
	}

	/** The account's primary email, only if GitHub has verified it. */
	public String getVerifiedPrimaryEmail(String token) {
		List<GhEmail> emails = call(() -> authorized(api.get().uri("/user/emails"), token).retrieve()
			.body(new ParameterizedTypeReference<List<GhEmail>>() {
			}));
		return emails == null ? null
				: emails.stream().filter(e -> e.primary() && e.verified()).map(GhEmail::email).findFirst().orElse(null);
	}

	public List<GhRepo> listRepositories(String token, int page, int perPage) {
		return call(() -> authorized(api.get()
			.uri("/user/repos?sort=pushed&affiliation=owner,collaborator&per_page={perPage}&page={page}", perPage,
					page),
				token)
			.retrieve()
			.body(new ParameterizedTypeReference<List<GhRepo>>() {
			}));
	}

	public GhRepo getRepository(String token, String owner, String repo) {
		return call(() -> authorized(api.get().uri("/repos/{owner}/{repo}", owner, repo), token).retrieve()
			.body(GhRepo.class));
	}

	public List<GhBranch> listBranches(String token, String owner, String repo) {
		return call(() -> authorized(api.get().uri("/repos/{owner}/{repo}/branches?per_page=100", owner, repo), token)
			.retrieve()
			.body(new ParameterizedTypeReference<List<GhBranch>>() {
			}));
	}

	/** Raw content of a file at a ref, or null when the file does not exist. */
	public String getFile(String token, String owner, String repo, String path, String ref) {
		try {
			return authorized(api.get().uri("/repos/{owner}/{repo}/contents/{path}?ref={ref}", owner, repo, path, ref),
					token)
				.accept(RAW)
				.retrieve()
				.body(String.class);
		}
		catch (HttpClientErrorException.NotFound ex) {
			return null;
		}
		catch (RestClientException ex) {
			throw translate(ex);
		}
	}

	public long createPushWebhook(String token, String owner, String repo, String callbackUrl, String secret) {
		Map<String, Object> body = Map.of("name", "web", "active", true, "events", List.of("push"), "config",
				Map.of("url", callbackUrl, "content_type", "json", "secret", secret, "insecure_ssl", "0"));
		GhHook hook = call(() -> authorized(api.post()
			.uri("/repos/{owner}/{repo}/hooks", owner, repo)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body), token)
			.retrieve()
			.body(GhHook.class));
		return hook.id();
	}

	public void deleteWebhook(String token, String owner, String repo, long hookId) {
		call(() -> authorized(api.delete().uri("/repos/{owner}/{repo}/hooks/{id}", owner, repo, hookId), token)
			.retrieve()
			.toBodilessEntity());
	}

	private static RestClient.RequestHeadersSpec<?> authorized(RestClient.RequestHeadersSpec<?> spec, String token) {
		return token == null ? spec : spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
	}

	private <T> T call(Supplier<T> request) {
		try {
			return request.get();
		}
		catch (RestClientException ex) {
			throw translate(ex);
		}
	}

	private ApiException translate(RestClientException ex) {
		if (ex instanceof HttpClientErrorException.Unauthorized) {
			return ApiException.conflict("GitHub authorization is no longer valid. Reconnect your GitHub account.");
		}
		if (ex instanceof HttpClientErrorException.NotFound) {
			return ApiException.notFound("GitHub resource");
		}
		if (ex instanceof HttpClientErrorException.Forbidden) {
			return ApiException.upstream("GitHub refused the request (rate limit or missing permission)");
		}
		log.warn("GitHub API call failed: {}", ex.getMessage());
		return ApiException.upstream("GitHub is unavailable or returned an error");
	}

}
