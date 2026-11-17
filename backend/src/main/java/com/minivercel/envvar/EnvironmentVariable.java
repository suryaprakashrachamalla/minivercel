package com.minivercel.envvar;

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

@Entity
@Table(name = "environment_variables")
public class EnvironmentVariable {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "project_id", nullable = false, updatable = false)
	private Project project;

	@Column(name = "key", nullable = false)
	private String key;

	/** AES-256-GCM ciphertext. The plain value is only ever decrypted for injection into a build. */
	@Column(name = "value_encrypted", nullable = false, columnDefinition = "text")
	private String valueEncrypted;

	/** Which deployments receive this variable. */
	@Column(name = "target_production", nullable = false)
	private boolean targetProduction = true;

	@Column(name = "target_preview", nullable = false)
	private boolean targetPreview = true;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt = Instant.now();

	protected EnvironmentVariable() {
		// required by JPA
	}

	public EnvironmentVariable(Project project, String key, String valueEncrypted) {
		this.project = project;
		this.key = key;
		this.valueEncrypted = valueEncrypted;
	}

	public void setValueEncrypted(String valueEncrypted) {
		this.valueEncrypted = valueEncrypted;
		this.updatedAt = Instant.now();
	}

	public void setTargets(boolean production, boolean preview) {
		this.targetProduction = production;
		this.targetPreview = preview;
		this.updatedAt = Instant.now();
	}

	public boolean isTargetProduction() {
		return targetProduction;
	}

	public boolean isTargetPreview() {
		return targetPreview;
	}

	public UUID getId() {
		return id;
	}

	public Project getProject() {
		return project;
	}

	public String getKey() {
		return key;
	}

	public String getValueEncrypted() {
		return valueEncrypted;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
