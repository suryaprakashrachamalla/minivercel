package com.minivercel.github;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Shapes of the GitHub REST API payloads this application reads, and the DTOs it returns. */
public final class GithubDtos {

	private GithubDtos() {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record GhUser(long id, String login, String name) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record GhEmail(String email, boolean primary, boolean verified) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record GhRepo(long id, String name, @JsonProperty("full_name") String fullName,
			@JsonProperty("private") boolean isPrivate, @JsonProperty("default_branch") String defaultBranch,
			String description, @JsonProperty("pushed_at") Instant pushedAt) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record GhBranch(String name) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record GhHook(long id) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record GhTokenResponse(@JsonProperty("access_token") String accessToken, String scope, String error,
			@JsonProperty("error_description") String errorDescription) {
	}

	public record RepositoryResponse(long id, String name, String fullName, boolean isPrivate,
			String defaultBranch, String description, Instant pushedAt) {

		public static RepositoryResponse of(GhRepo repo) {
			return new RepositoryResponse(repo.id(), repo.name(), repo.fullName(), repo.isPrivate(),
					repo.defaultBranch(), repo.description(), repo.pushedAt());
		}
	}

	public record ConnectionResponse(boolean oauthConfigured, boolean connected, String login, Instant connectedAt) {
	}

	public record AuthorizeUrlResponse(String authorizeUrl) {
	}

}
