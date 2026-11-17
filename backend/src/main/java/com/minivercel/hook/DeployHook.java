package com.minivercel.hook;

import java.time.Instant;
import java.util.UUID;

import com.minivercel.project.Project;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** A secret URL that deploys one branch of a project when called (CMS publish, cron, CI). */
@Entity
@Table(name = "deploy_hooks")
public class DeployHook {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "project_id", nullable = false, updatable = false)
	private Project project;

	@Column(nullable = false, length = 100)
	private String name;

	@Column(nullable = false)
	private String branch;

	/** SHA-256 of the URL token: how incoming calls are matched. */
	@Column(name = "token_hash", nullable = false, unique = true, length = 64)
	private String tokenHash;

	/** The token itself, encrypted, so the owner can copy the URL again later. */
	@Column(name = "token_encrypted", nullable = false, columnDefinition = "text")
	private String tokenEncrypted;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	@Column(name = "last_triggered_at")
	private Instant lastTriggeredAt;

	protected DeployHook() {
		// required by JPA
	}

	public DeployHook(Project project, String name, String branch, String tokenHash, String tokenEncrypted) {
		this.project = project;
		this.name = name;
		this.branch = branch;
		this.tokenHash = tokenHash;
		this.tokenEncrypted = tokenEncrypted;
	}

	public void triggered() {
		this.lastTriggeredAt = Instant.now();
	}

	public UUID getId() {
		return id;
	}

	public Project getProject() {
		return project;
	}

	public String getName() {
		return name;
	}

	public String getBranch() {
		return branch;
	}

	public String getTokenEncrypted() {
		return tokenEncrypted;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getLastTriggeredAt() {
		return lastTriggeredAt;
	}

}
