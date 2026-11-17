package com.minivercel.webhook;

import java.util.UUID;
import java.util.regex.Pattern;

import com.minivercel.common.ApiException;
import com.minivercel.crypto.SecretCipher;
import com.minivercel.deployment.DeploymentService;
import com.minivercel.deployment.DeploymentTrigger;
import com.minivercel.project.Project;
import com.minivercel.project.ProjectRepository;
import com.minivercel.queue.DeploymentQueue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class WebhookService {

	private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

	private static final String BRANCH_PREFIX = "refs/heads/";

	private static final Pattern BRANCH = Pattern.compile("^[A-Za-z0-9._/-]{1,255}$");

	private static final Pattern SHA = Pattern.compile("^[0-9a-f]{40}$");

	private static final String ZERO_SHA = "0".repeat(40);

	private final ProjectRepository projects;

	private final WebhookDeliveryRepository deliveries;

	private final DeploymentService deploymentService;

	private final DeploymentQueue queue;

	private final SecretCipher cipher;

	private final JsonMapper mapper;

	private final TransactionTemplate transactions;

	public WebhookService(ProjectRepository projects, WebhookDeliveryRepository deliveries,
			DeploymentService deploymentService, DeploymentQueue queue, SecretCipher cipher, JsonMapper mapper,
			TransactionTemplate transactions) {
		this.projects = projects;
		this.deliveries = deliveries;
		this.deploymentService = deploymentService;
		this.queue = queue;
		this.cipher = cipher;
		this.mapper = mapper;
		this.transactions = transactions;
	}

	public record WebhookResult(String status, UUID deploymentId) {
	}

	public WebhookResult handle(String event, String deliveryId, String signature, byte[] body) {
		if (event == null || deliveryId == null || deliveryId.length() > 100 || signature == null) {
			throw ApiException.badRequest("Missing GitHub webhook headers");
		}
		JsonNode payload;
		try {
			payload = mapper.readTree(body);
		}
		catch (JacksonException ex) {
			throw ApiException.badRequest("Webhook body is not valid JSON");
		}

		// The repository id only selects which secrets to try. Nothing in the payload is trusted
		// until one of those secrets reproduces the signature over the exact bytes received.
		long repoId = payload.path("repository").path("id").asLong(-1);
		Project project = projects.findByGithubRepoId(repoId)
			.stream()
			.filter(candidate -> candidate.getWebhookSecretEncrypted() != null)
			.filter(candidate -> WebhookSignature.matches(cipher.decrypt(candidate.getWebhookSecretEncrypted()), body,
					signature))
			.findFirst()
			.orElseThrow(() -> ApiException.unauthorized("Invalid webhook signature"));

		if (deliveries.existsByDeliveryId(deliveryId)) {
			return new WebhookResult("duplicate", null);
		}
		Push push = "push".equals(event) ? parsePush(payload) : null;
		try {
			// One transaction for "remember this delivery" and "create the deployment". If GitHub
			// redelivers concurrently, the unique delivery id makes one of the two roll back whole.
			UUID deploymentId = transactions.execute(status -> {
				WebhookDelivery delivery = deliveries.saveAndFlush(new WebhookDelivery(deliveryId, project.getId(),
						truncate(event, 50), WebhookDeliveryStatus.IGNORED, null));
				if (push == null) {
					return null;
				}
				UUID id = deploymentService.createRecord(project.getId(), DeploymentTrigger.WEBHOOK, push.branch(),
						push.sha(), push.message(), push.author());
				delivery = deliveries.findById(delivery.getId()).orElseThrow();
				delivery.complete(WebhookDeliveryStatus.PROCESSED, id);
				return id;
			});
			if (deploymentId == null) {
				return new WebhookResult("ignored", null);
			}
			queue.enqueue(deploymentId);
			log.info("Webhook delivery {} queued deployment {} for project {} ({})", deliveryId, deploymentId,
					project.getId(), push.branch());
			return new WebhookResult("queued", deploymentId);
		}
		catch (DataIntegrityViolationException ex) {
			return new WebhookResult("duplicate", null);
		}
	}

	private record Push(String branch, String sha, String message, String author) {
	}

	/** Returns null for pushes that should not deploy: tags, branch deletions, odd refs. */
	private static Push parsePush(JsonNode payload) {
		String ref = payload.path("ref").asString("");
		String sha = payload.path("after").asString("");
		if (!ref.startsWith(BRANCH_PREFIX) || payload.path("deleted").asBoolean(false) || ZERO_SHA.equals(sha)
				|| !SHA.matcher(sha).matches()) {
			return null;
		}
		String branch = ref.substring(BRANCH_PREFIX.length());
		if (!BRANCH.matcher(branch).matches() || branch.startsWith("-") || branch.contains("..")) {
			return null;
		}
		JsonNode head = payload.path("head_commit");
		String message = head.path("message").asString("");
		String firstLine = message.lines().findFirst().orElse("");
		String author = head.path("author").path("name").asString(null);
		return new Push(branch, sha, firstLine, author);
	}

	private static String truncate(String value, int max) {
		return value.length() > max ? value.substring(0, max) : value;
	}

}
