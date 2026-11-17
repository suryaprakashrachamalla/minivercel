package com.minivercel.hook;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.minivercel.common.ApiException;
import com.minivercel.config.AppProperties;
import com.minivercel.crypto.SecretCipher;
import com.minivercel.deployment.DeploymentService;
import com.minivercel.deployment.DeploymentTrigger;
import com.minivercel.project.BuildInputs;
import com.minivercel.project.Project;
import com.minivercel.project.ProjectService;
import com.minivercel.queue.DeploymentQueue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class DeployHookService {

	private static final Logger log = LoggerFactory.getLogger(DeployHookService.class);

	private static final int MAX_PER_PROJECT = 10;

	private final DeployHookRepository hooks;

	private final ProjectService projects;

	private final DeploymentService deployments;

	private final DeploymentQueue queue;

	private final SecretCipher cipher;

	private final AppProperties properties;

	private final TransactionTemplate transactions;

	private final SecureRandom random = new SecureRandom();

	public DeployHookService(DeployHookRepository hooks, ProjectService projects, DeploymentService deployments,
			DeploymentQueue queue, SecretCipher cipher, AppProperties properties, TransactionTemplate transactions) {
		this.hooks = hooks;
		this.projects = projects;
		this.deployments = deployments;
		this.queue = queue;
		this.cipher = cipher;
		this.properties = properties;
		this.transactions = transactions;
	}

	public record HookResponse(UUID id, String name, String branch, String url, Instant createdAt,
			Instant lastTriggeredAt) {
	}

	/** Same shape as the response of a well-known hosting API, so existing scripts can parse it. */
	public record TriggerResponse(Job job) {

		public record Job(UUID id, String state, Instant createdAt) {
		}
	}

	@Transactional(readOnly = true)
	public List<HookResponse> list(UUID userId, UUID projectId) {
		projects.require(userId, projectId);
		return hooks.findByProjectIdOrderByCreatedAt(projectId).stream().map(this::toResponse).toList();
	}

	@Transactional
	public HookResponse create(UUID userId, UUID projectId, String name, String branch) {
		Project project = projects.require(userId, projectId);
		String cleanName = name == null ? "" : name.trim();
		if (cleanName.isEmpty() || cleanName.length() > 100) {
			throw ApiException.badRequest("Name is required (at most 100 characters)");
		}
		String cleanBranch = (branch == null || branch.isBlank()) ? project.getProductionBranch()
				: BuildInputs.requireBranch(branch.trim());
		if (hooks.countByProjectId(projectId) >= MAX_PER_PROJECT) {
			throw ApiException.conflict("A project can have at most " + MAX_PER_PROJECT + " deploy hooks");
		}
		byte[] bytes = new byte[24];
		random.nextBytes(bytes);
		String token = HexFormat.of().formatHex(bytes);
		DeployHook hook = hooks.save(new DeployHook(project, cleanName, cleanBranch, sha256(token), cipher.encrypt(token)));
		log.info("User {} created deploy hook {} for project {}", userId, hook.getId(), projectId);
		return toResponse(hook);
	}

	@Transactional
	public void delete(UUID userId, UUID projectId, UUID hookId) {
		projects.require(userId, projectId);
		hooks.delete(hooks.findByIdAndProjectId(hookId, projectId).orElseThrow(() -> ApiException.notFound("Deploy hook")));
	}

	/** Public: whoever holds the URL may deploy that branch, nothing more. */
	public TriggerResponse trigger(String token) {
		if (token == null || !token.matches("[0-9a-f]{48}")) {
			throw ApiException.notFound("Deploy hook");
		}
		UUID deploymentId = transactions.execute(status -> {
			DeployHook hook = hooks.findByTokenHash(sha256(token)).orElseThrow(() -> ApiException.notFound("Deploy hook"));
			hook.triggered();
			return deployments.createRecord(hook.getProject().getId(), DeploymentTrigger.DEPLOY_HOOK, hook.getBranch(),
					null, null, null);
		});
		queue.enqueue(deploymentId);
		log.info("Deploy hook queued deployment {}", deploymentId);
		return new TriggerResponse(new TriggerResponse.Job(deploymentId, "PENDING", Instant.now()));
	}

	private HookResponse toResponse(DeployHook hook) {
		String base = properties.webhooksEnabled() ? properties.publicUrl() : properties.frontendUrl();
		String url = base.replaceAll("/+$", "") + "/api/deploy-hooks/" + cipher.decrypt(hook.getTokenEncrypted());
		return new HookResponse(hook.getId(), hook.getName(), hook.getBranch(), url, hook.getCreatedAt(),
				hook.getLastTriggeredAt());
	}

	private static String sha256(String value) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
