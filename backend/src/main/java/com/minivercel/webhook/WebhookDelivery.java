package com.minivercel.webhook;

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
 * Record of one GitHub webhook delivery. The unique delivery id is what makes webhook handling
 * idempotent: a redelivered event fails the insert instead of triggering a second build.
 */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "delivery_id", nullable = false, updatable = false, unique = true, length = 100)
	private String deliveryId;

	@Column(name = "project_id")
	private UUID projectId;

	@Column(nullable = false, updatable = false, length = 50)
	private String event;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private WebhookDeliveryStatus status;

	@Column(name = "deployment_id")
	private UUID deploymentId;

	@Column(name = "received_at", nullable = false, updatable = false)
	private Instant receivedAt = Instant.now();

	protected WebhookDelivery() {
		// required by JPA
	}

	public WebhookDelivery(String deliveryId, UUID projectId, String event, WebhookDeliveryStatus status,
			UUID deploymentId) {
		this.deliveryId = deliveryId;
		this.projectId = projectId;
		this.event = event;
		this.status = status;
		this.deploymentId = deploymentId;
	}

	public void complete(WebhookDeliveryStatus status, UUID deploymentId) {
		this.status = status;
		this.deploymentId = deploymentId;
	}

	public UUID getId() {
		return id;
	}

	public String getDeliveryId() {
		return deliveryId;
	}

	public UUID getProjectId() {
		return projectId;
	}

	public String getEvent() {
		return event;
	}

	public WebhookDeliveryStatus getStatus() {
		return status;
	}

	public UUID getDeploymentId() {
		return deploymentId;
	}

	public Instant getReceivedAt() {
		return receivedAt;
	}

}
