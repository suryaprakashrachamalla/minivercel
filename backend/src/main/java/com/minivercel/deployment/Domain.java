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

/** A hostname and the deployment it currently serves. Rollback repoints a PRODUCTION domain. */
@Entity
@Table(name = "domains")
public class Domain {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "project_id", nullable = false, updatable = false)
	private Project project;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "deployment_id", nullable = false)
	private Deployment deployment;

	@Column(nullable = false, unique = true)
	private String hostname;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 20)
	private DomainType type;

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

	public void pointTo(Deployment deployment) {
		this.deployment = deployment;
		this.updatedAt = Instant.now();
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

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
