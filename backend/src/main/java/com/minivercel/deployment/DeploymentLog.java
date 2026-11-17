package com.minivercel.deployment;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One line of build output. References the deployment by id only: log lines are written in
 * high volume, and loading the parent entity for each one would be wasted work.
 */
@Entity
@Table(name = "deployment_logs")
public class DeploymentLog {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "deployment_id", nullable = false, updatable = false)
	private UUID deploymentId;

	@Column(nullable = false, updatable = false)
	private int sequence;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 10)
	private LogStream stream;

	@Column(nullable = false, updatable = false, columnDefinition = "text")
	private String message;

	@Column(name = "logged_at", nullable = false, updatable = false)
	private Instant loggedAt = Instant.now();

	protected DeploymentLog() {
		// required by JPA
	}

	public DeploymentLog(UUID deploymentId, int sequence, LogStream stream, String message) {
		this.deploymentId = deploymentId;
		this.sequence = sequence;
		this.stream = stream;
		this.message = message;
	}

	public Long getId() {
		return id;
	}

	public UUID getDeploymentId() {
		return deploymentId;
	}

	public int getSequence() {
		return sequence;
	}

	public LogStream getStream() {
		return stream;
	}

	public String getMessage() {
		return message;
	}

	public Instant getLoggedAt() {
		return loggedAt;
	}

}
