package com.minivercel.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.minivercel.crypto.SecretCipher;
import com.minivercel.deployment.Deployment;
import com.minivercel.deployment.DeploymentStatus;
import com.minivercel.deployment.DeploymentTrigger;
import com.minivercel.deployment.DeploymentType;
import com.minivercel.project.ProjectRepository;
import com.minivercel.support.IntegrationTest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;

class WebhookIntegrationTest extends IntegrationTest {

	private static final String SHA = "a".repeat(40);

	@Autowired
	private ProjectRepository projects;

	@Autowired
	private WebhookDeliveryRepository deliveries;

	@Autowired
	private SecretCipher cipher;

	@Autowired
	private TransactionTemplate transactions;

	private UUID projectId;

	private long repoId;

	private String secret;

	/** A project whose GitHub webhook was registered with a known secret. */
	@BeforeEach
	void projectWithWebhook() throws Exception {
		TestUser user = register();
		repoId = randomRepoId();
		projectId = id(createProject(user, "octocat/hooked-" + unique(), repoId, null));
		secret = "whsec-" + UUID.randomUUID();
		transactions.executeWithoutResult(status -> projects.findById(projectId)
			.orElseThrow()
			.setWebhook(99L, cipher.encrypt(secret)));
	}

	private String pushPayload(String ref, String after) {
		return """
				{"ref":"%s","after":"%s","deleted":false,
				 "repository":{"id":%d,"full_name":"octocat/hooked"},
				 "head_commit":{"message":"Fix header\\n\\nLonger description","author":{"name":"Grace Hopper"}}}
				""".formatted(ref, after, repoId);
	}

	private MockHttpServletRequestBuilder webhook(String event, String deliveryId, String body, String signature) {
		return post("/api/webhooks/github").contentType(MediaType.APPLICATION_JSON)
			.header("X-GitHub-Event", event)
			.header("X-GitHub-Delivery", deliveryId)
			.header("X-Hub-Signature-256", signature)
			.content(body.getBytes(StandardCharsets.UTF_8));
	}

	private JsonNode deliver(String event, String deliveryId, String body, int expectedStatus) throws Exception {
		String signature = WebhookSignature.sign(secret, body.getBytes(StandardCharsets.UTF_8));
		return call(webhook(event, deliveryId, body, signature), expectedStatus);
	}

	@Test
	void signedPushToTheProductionBranchQueuesAProductionDeployment() throws Exception {
		JsonNode result = deliver("push", UUID.randomUUID().toString(), pushPayload("refs/heads/main", SHA), 200);

		assertThat(result.path("status").asString()).isEqualTo("queued");
		Deployment deployment = deployments.findById(UUID.fromString(result.path("deploymentId").asString()))
			.orElseThrow();
		assertThat(deployment.getStatus()).isEqualTo(DeploymentStatus.QUEUED);
		assertThat(deployment.getTrigger()).isEqualTo(DeploymentTrigger.WEBHOOK);
		assertThat(deployment.getType()).isEqualTo(DeploymentType.PRODUCTION);
		assertThat(deployment.getCommitSha()).isEqualTo(SHA);
		assertThat(deployment.getCommitMessage()).isEqualTo("Fix header");
		assertThat(deployment.getCommitAuthor()).isEqualTo("Grace Hopper");

		// The worker builds exactly the pushed commit, not whatever the branch points to later.
		pipeline.run(deployment.getId());
		assertThat(docker.spec("clone").env()).containsEntry("MV_GIT_REF", SHA);
	}

	@Test
	void pushToAnotherBranchQueuesAPreview() throws Exception {
		JsonNode result = deliver("push", UUID.randomUUID().toString(), pushPayload("refs/heads/feature/x", SHA), 200);

		Deployment deployment = deployments.findById(UUID.fromString(result.path("deploymentId").asString()))
			.orElseThrow();
		assertThat(deployment.getType()).isEqualTo(DeploymentType.PREVIEW);
		assertThat(deployment.getBranch()).isEqualTo("feature/x");
	}

	@Test
	void redeliveredWebhooksAreProcessedOnce() throws Exception {
		String deliveryId = UUID.randomUUID().toString();
		String body = pushPayload("refs/heads/main", SHA);

		assertThat(deliver("push", deliveryId, body, 200).path("status").asString()).isEqualTo("queued");
		assertThat(deliver("push", deliveryId, body, 200).path("status").asString()).isEqualTo("duplicate");

		assertThat(deployments.findAll().stream().filter(d -> d.getProject().getId().equals(projectId)))
			.hasSize(1);
		assertThat(deliveries.existsByDeliveryId(deliveryId)).isTrue();
	}

	@Test
	void invalidSignaturesAreRejected() throws Exception {
		String body = pushPayload("refs/heads/main", SHA);

		call(webhook("push", UUID.randomUUID().toString(), body,
				WebhookSignature.sign("wrong-secret", body.getBytes(StandardCharsets.UTF_8))), 401);
		call(webhook("push", UUID.randomUUID().toString(), body, "sha256=" + "0".repeat(64)), 401);
		call(webhook("push", UUID.randomUUID().toString(), body, "not-a-signature"), 401);

		// Signed correctly, but the body was altered afterwards.
		String signature = WebhookSignature.sign(secret, body.getBytes(StandardCharsets.UTF_8));
		call(webhook("push", UUID.randomUUID().toString(), body.replace("main", "evil"), signature), 401);

		assertThat(deployments.findAll().stream().filter(d -> d.getProject().getId().equals(projectId))).isEmpty();
	}

	@Test
	void missingHeadersAreABadRequest() throws Exception {
		call(post("/api/webhooks/github").contentType(MediaType.APPLICATION_JSON).content("{}"), 400);
	}

	@Test
	void eventsThatShouldNotDeployAreIgnored() throws Exception {
		assertThat(deliver("ping", UUID.randomUUID().toString(), pushPayload("refs/heads/main", SHA), 200)
			.path("status").asString()).isEqualTo("ignored");
		assertThat(deliver("push", UUID.randomUUID().toString(), pushPayload("refs/tags/v1.0.0", SHA), 200)
			.path("status").asString()).isEqualTo("ignored");
		assertThat(deliver("push", UUID.randomUUID().toString(), pushPayload("refs/heads/main", "0".repeat(40)), 200)
			.path("status").asString()).as("branch deletion").isEqualTo("ignored");

		assertThat(deployments.findAll().stream().filter(d -> d.getProject().getId().equals(projectId))).isEmpty();
	}

}
