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

/**
 * A hostname and the deployment it currently serves. Production, branch and verified custom
 * domains are repointed as new deployments become ready or the user rolls back.
 */
@Entity
@Table(name = "domains")
public class Domain {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "project_id", nullable = false, updatable = false)
	private Project project;

	/** Null only for a custom domain added before the project had a production deployment. */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "deployment_id")
	private Deployment deployment;

	@Column(nullable = false, unique = true)
	private String hostname;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 20)
	private DomainType type;

	/** Set for BRANCH aliases. */
	@Column
	private String branch;

	/** Custom domains serve traffic only once DNS proves the user controls them. */
	@Column(nullable = false)
	private boolean verified = true;

	@Column(name = "verification_token", length = 64)
	private String verificationToken;

	@Column(name = "verified_at")
	private Instant verifiedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt = Instant.now();

	protected Domain() {
		// required by JPA
	}

	public Domain(Project project, Deployment deployment, String hostname, DomainType type) {
		this.project = project;
		this.deployment = deployment;
		this.hostname = hostname;
		this.type = type;
	}

	public static Domain branchAlias(Project project, Deployment deployment, String hostname, String branch) {
		Domain domain = new Domain(project, deployment, hostname, DomainType.BRANCH);
		domain.branch = branch;
		return domain;
	}

	public static Domain custom(Project project, Deployment production, String hostname, String token,
			boolean verified) {
		Domain domain = new Domain(project, production, hostname, DomainType.CUSTOM);
		domain.verificationToken = token;
		domain.verified = verified;
		domain.verifiedAt = verified ? Instant.now() : null;
		return domain;
	}

	public void pointTo(Deployment deployment) {
		this.deployment = deployment;
		this.updatedAt = Instant.now();
	}

	public void markVerified() {
		this.verified = true;
		this.verifiedAt = Instant.now();
		this.updatedAt = this.verifiedAt;
	}

	public UUID getId() {
		return id;
	}

	public Project getProject() {
		return project;
	}

	public Deployment getDeployment() {
		return deployment;
	}

	public String getHostname() {
		return hostname;
	}

	public DomainType getType() {
		return type;
	}

	public String getBranch() {
		return branch;
	}

	public boolean isVerified() {
		return verified;
	}

	public String getVerificationToken() {
		return verificationToken;
	}

	public Instant getVerifiedAt() {
		return verifiedAt;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
