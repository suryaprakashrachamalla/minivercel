package com.minivercel.project;

import java.time.Instant;
import java.util.UUID;

import com.minivercel.user.User;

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
@Table(name = "projects")
public class Project {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "owner_id", nullable = false, updatable = false)
	private User owner;

	@Column(nullable = false, length = 100)
	private String name;

	/** DNS-safe, globally unique label used as the production hostname. */
	@Column(nullable = false, unique = true, length = 48)
	private String slug;

	@Column(name = "github_repo_id", nullable = false)
	private long githubRepoId;

	@Column(name = "repo_full_name", nullable = false)
	private String repoFullName;

	@Column(name = "production_branch", nullable = false)
	private String productionBranch;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Framework framework;

	@Column(name = "install_command", length = 500)
	private String installCommand;

	@Column(name = "build_command", length = 500)
	private String buildCommand;

	@Column(name = "output_directory")
	private String outputDirectory;

	/** Subdirectory holding the app in a monorepo; null means the repository root. */
	@Column(name = "root_directory")
	private String rootDirectory;

	@Column(name = "node_version", nullable = false, length = 4)
	private String nodeVersion = "22";

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Protection protection = Protection.NONE;

	/** BCrypt hash of the password visitors must enter on protected hostnames. */
	@Column(name = "protection_password_hash", length = 100)
	private String protectionPasswordHash;

	@Column(name = "github_webhook_id")
	private Long githubWebhookId;

	@Column(name = "webhook_secret_encrypted", columnDefinition = "text")
	private String webhookSecretEncrypted;

	/** Kept as a plain id (not a relation) because projects and deployments reference each other. */
	@Column(name = "production_deployment_id")
	private UUID productionDeploymentId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt = Instant.now();

	protected Project() {
		// required by JPA
	}

	public Project(User owner, String name, String slug, long githubRepoId, String repoFullName,
			String productionBranch, Framework framework) {
		this.owner = owner;
		this.name = name;
		this.slug = slug;
		this.githubRepoId = githubRepoId;
		this.repoFullName = repoFullName;
		this.productionBranch = productionBranch;
		this.framework = framework;
	}

	public void rename(String name) {
		this.name = name;
		touch();
	}

	public void setProductionBranch(String productionBranch) {
		this.productionBranch = productionBranch;
		touch();
	}

	public void setFramework(Framework framework) {
		this.framework = framework;
		touch();
	}

	public void setBuildSettings(String installCommand, String buildCommand, String outputDirectory) {
		this.installCommand = installCommand;
		this.buildCommand = buildCommand;
		this.outputDirectory = outputDirectory;
		touch();
	}

	public void setRootDirectory(String rootDirectory) {
		this.rootDirectory = rootDirectory;
		touch();
	}

	public void setNodeVersion(String nodeVersion) {
		this.nodeVersion = nodeVersion;
		touch();
	}

	/** @param passwordHash required unless protection is NONE (then it is cleared) */
	public void setProtection(Protection protection, String passwordHash) {
		this.protection = protection;
		this.protectionPasswordHash = protection == Protection.NONE ? null : passwordHash;
		touch();
	}

	public String getRootDirectory() {
		return rootDirectory;
	}

	public String getNodeVersion() {
		return nodeVersion;
	}

	public Protection getProtection() {
		return protection;
	}

	public String getProtectionPasswordHash() {
		return protectionPasswordHash;
	}

	public void setWebhook(Long githubWebhookId, String webhookSecretEncrypted) {
		this.githubWebhookId = githubWebhookId;
		this.webhookSecretEncrypted = webhookSecretEncrypted;
		touch();
	}

	private void touch() {
		this.updatedAt = Instant.now();
	}

	public UUID getId() {
		return id;
	}

	public User getOwner() {
		return owner;
	}

	public String getName() {
		return name;
	}

	public String getSlug() {
		return slug;
	}

	public long getGithubRepoId() {
		return githubRepoId;
	}

	public String getRepoFullName() {
		return repoFullName;
	}

	public String getProductionBranch() {
		return productionBranch;
	}

	public Framework getFramework() {
		return framework;
	}

	public String getInstallCommand() {
		return installCommand;
	}

	public String getBuildCommand() {
		return buildCommand;
	}

	public String getOutputDirectory() {
		return outputDirectory;
	}

	public Long getGithubWebhookId() {
		return githubWebhookId;
	}

	public String getWebhookSecretEncrypted() {
		return webhookSecretEncrypted;
	}

	public UUID getProductionDeploymentId() {
		return productionDeploymentId;
	}

	public void setProductionDeploymentId(UUID productionDeploymentId) {
		this.productionDeploymentId = productionDeploymentId;
		this.updatedAt = Instant.now();
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
