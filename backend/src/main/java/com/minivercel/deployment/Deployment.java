package com.minivercel.deployment;

import java.time.Instant;
import java.util.UUID;

import com.minivercel.project.Project;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "deployments")
public class Deployment {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "project_id", nullable = false, updatable = false)
	private Project project;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private DeploymentStatus status = DeploymentStatus.QUEUED;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private DeploymentType type;

	@Enumerated(EnumType.STRING)
	@Column(name = "trigger", nullable = false, length = 20)
	private DeploymentTrigger trigger;

	@Column(nullable = false)
	private String branch;

	@Column(name = "commit_sha", length = 40)
	private String commitSha;

	@Column(name = "commit_message", length = 500)
	private String commitMessage;

	@Column(name = "commit_author")
	private String commitAuthor;

	/** Hostname label of this deployment's immutable URL. */
	@Column(name = "url_slug", nullable = false, unique = true, length = 63)
	private String urlSlug;

	@Column(nullable = false)
	private int attempt;

	@Column(name = "error_message", length = 1000)
	private String errorMessage;

	@Column(name = "queued_at", nullable = false, updatable = false)
	private Instant queuedAt = Instant.now();

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "finished_at")
	private Instant finishedAt;

	@Column(name = "heartbeat_at")
	private Instant heartbeatAt;

	/** False for "Redeploy without cache": install from scratch. */
	@Column(name = "use_build_cache", nullable = false)
	private boolean useBuildCache = true;

	protected Deployment() {
		// required by JPA
	}

	public Deployment(Project project, DeploymentType type, DeploymentTrigger trigger, String branch,
			String urlSlug) {
		this.project = project;
		this.type = type;
		this.trigger = trigger;
		this.branch = branch;
		this.urlSlug = urlSlug;
	}

	public void setCommit(String commitSha, String commitMessage, String commitAuthor) {
		this.commitSha = commitSha;
		this.commitMessage = truncate(commitMessage, 500);
		this.commitAuthor = truncate(commitAuthor, 255);
	}

	private static String truncate(String value, int max) {
		return (value != null && value.length() > max) ? value.substring(0, max) : value;
	}

	public boolean isUseBuildCache() {
		return useBuildCache;
	}

	public void setUseBuildCache(boolean useBuildCache) {
		this.useBuildCache = useBuildCache;
	}

	public Instant getHeartbeatAt() {
		return heartbeatAt;
	}

	public UUID getId() {
		return id;
	}

	public Project getProject() {
		return project;
	}

	public DeploymentStatus getStatus() {
		return status;
	}

	public DeploymentType getType() {
		return type;
	}

	public DeploymentTrigger getTrigger() {
		return trigger;
	}

	public String getBranch() {
		return branch;
	}

	public String getCommitSha() {
		return commitSha;
	}

	public String getCommitMessage() {
		return commitMessage;
	}

	public String getCommitAuthor() {
		return commitAuthor;
	}

	public String getUrlSlug() {
		return urlSlug;
	}

	public int getAttempt() {
		return attempt;
	}

	public String getErrorMessage() {
		return errorMessage;
	}

	public Instant getQueuedAt() {
		return queuedAt;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getFinishedAt() {
		return finishedAt;
	}

}
