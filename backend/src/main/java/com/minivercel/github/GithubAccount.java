package com.minivercel.github;

import java.time.Instant;
import java.util.UUID;

import com.minivercel.user.User;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "github_accounts")
public class GithubAccount {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, updatable = false, unique = true)
	private User user;

	@Column(name = "github_user_id", nullable = false, unique = true)
	private long githubUserId;

	@Column(nullable = false, length = 100)
	private String login;

	/** Encrypted OAuth token. Decrypted only inside the backend, never serialized to clients. */
	@Column(name = "access_token_encrypted", nullable = false, columnDefinition = "text")
	private String accessTokenEncrypted;

	@Column(nullable = false)
	private String scopes;

	@Column(name = "connected_at", nullable = false)
	private Instant connectedAt = Instant.now();

	protected GithubAccount() {
		// required by JPA
	}

	public GithubAccount(User user, long githubUserId, String login, String accessTokenEncrypted, String scopes) {
		this.user = user;
		this.githubUserId = githubUserId;
		this.login = login;
		this.accessTokenEncrypted = accessTokenEncrypted;
		this.scopes = scopes;
	}

	public void refresh(String login, String accessTokenEncrypted, String scopes) {
		this.login = login;
		this.accessTokenEncrypted = accessTokenEncrypted;
		this.scopes = scopes;
		this.connectedAt = Instant.now();
	}

	public UUID getId() {
		return id;
	}

	public User getUser() {
		return user;
	}

	public long getGithubUserId() {
		return githubUserId;
	}

	public String getLogin() {
		return login;
	}

	public String getAccessTokenEncrypted() {
		return accessTokenEncrypted;
	}

	public String getScopes() {
		return scopes;
	}

	public Instant getConnectedAt() {
		return connectedAt;
	}

}
