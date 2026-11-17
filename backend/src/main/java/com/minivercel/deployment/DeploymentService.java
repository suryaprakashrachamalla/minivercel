package com.minivercel.deployment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.minivercel.common.ApiException;
import com.minivercel.common.PageResponse;
import com.minivercel.deployment.DeploymentDtos.DeployRequest;
import com.minivercel.deployment.DeploymentDtos.DeploymentResponse;
import com.minivercel.deployment.DeploymentDtos.LogLine;
import com.minivercel.deployment.DeploymentDtos.LogPage;
import com.minivercel.hosting.HostingService;
import com.minivercel.project.BuildInputs;
import com.minivercel.project.Project;
import com.minivercel.project.ProjectRepository;
import com.minivercel.project.SlugGenerator;
import com.minivercel.queue.DeploymentQueue;
import com.minivercel.storage.StorageProvider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** API-side deployment operations. Nothing here runs a build; builds belong to the worker. */
@Service
public class DeploymentService {

	private static final Logger log = LoggerFactory.getLogger(DeploymentService.class);

	private final DeploymentRepository deployments;

	private final DeploymentLogRepository logs;

	private final DeploymentArtifactRepository artifacts;

	private final ProjectRepository projects;

	private final DeploymentQueue queue;

	private final DeploymentEvents events;

	private final HostingService hostingService;

	private final DeploymentMapper mapper;

	private final TransactionTemplate transactions;

	private final StorageProvider storage;

	public DeploymentService(DeploymentRepository deployments, DeploymentLogRepository logs,
			DeploymentArtifactRepository artifacts, ProjectRepository projects, DeploymentQueue queue,
			DeploymentEvents events, HostingService hostingService, DeploymentMapper mapper,
			TransactionTemplate transactions, StorageProvider storage) {
		this.deployments = deployments;
		this.logs = logs;
		this.artifacts = artifacts;
		this.projects = projects;
		this.queue = queue;
		this.events = events;
		this.hostingService = hostingService;
		this.mapper = mapper;
		this.transactions = transactions;
		this.storage = storage;
	}

	/**
	 * "Deploy" button. Records the deployment, puts it on the queue and returns at once; the
	 * HTTP request never waits for the build.
	 */
	public DeploymentResponse deploy(UUID userId, UUID projectId, DeployRequest request) {
		Project project = projects.findByIdAndOwnerId(projectId, userId)
			.orElseThrow(() -> ApiException.notFound("Project"));
		boolean useCache = request == null || request.useBuildCache() == null || request.useBuildCache();
		UUID id;
		if (request != null && request.redeployOf() != null) {
			// Redeploy: the same branch and exact commit again, e.g. after changing env vars.
			Deployment original = deployments.findOwned(request.redeployOf(), userId)
				.filter(d -> d.getProject().getId().equals(projectId))
				.orElseThrow(() -> ApiException.notFound("Deployment"));
			id = transactions.execute(status -> createRecord(projectId, DeploymentTrigger.REDEPLOY,
					original.getBranch(), original.getCommitSha(), original.getCommitMessage(),
					original.getCommitAuthor(), useCache));
		}
		else {
			String branch = (request == null || request.branch() == null || request.branch().isBlank())
					? project.getProductionBranch() : BuildInputs.requireBranch(request.branch().trim());
			id = transactions.execute(
					status -> createRecord(projectId, DeploymentTrigger.MANUAL, branch, null, null, null, useCache));
		}
		// Enqueue only after the commit, so a worker can never see the id before the row exists.
		queue.enqueue(id);
		log.info("User {} queued deployment {} for project {}", userId, id, projectId);
		return get(userId, id);
	}

	/**
	 * Inserts the QUEUED row. Joins the caller's transaction; the caller must enqueue the
	 * returned id after that transaction commits.
	 */
	@Transactional
	public UUID createRecord(UUID projectId, DeploymentTrigger trigger, String branch, String commitSha,
			String commitMessage, String commitAuthor) {
		return createRecord(projectId, trigger, branch, commitSha, commitMessage, commitAuthor, true);
	}

	@Transactional
	public UUID createRecord(UUID projectId, DeploymentTrigger trigger, String branch, String commitSha,
			String commitMessage, String commitAuthor, boolean useBuildCache) {
		deployments.supersedeQueued(projectId, branch, Instant.now(), "Superseded by a newer deployment",
				DeploymentStatus.QUEUED, DeploymentStatus.CANCELLED);
		Project project = projects.findById(projectId).orElseThrow(() -> ApiException.notFound("Project"));
		DeploymentType type = branch.equals(project.getProductionBranch()) ? DeploymentType.PRODUCTION
				: DeploymentType.PREVIEW;
		String label = project.getSlug() + "-" + SlugGenerator.randomSuffix(7);
		Deployment deployment = new Deployment(project, type, trigger, branch, label);
		deployment.setCommit(commitSha, commitMessage, commitAuthor);
		deployment.setUseBuildCache(useBuildCache);
		return deployments.save(deployment).getId();
	}

	/**
	 * Deletes a finished deployment, its URL and its stored files. The current production
	 * deployment cannot be deleted: promote another one first.
	 */
	public void delete(UUID userId, UUID deploymentId) {
		String storageKey = transactions.execute(status -> {
			Deployment deployment = require(userId, deploymentId);
			if (!deployment.getStatus().isTerminal()) {
				throw ApiException.conflict("Cancel the deployment before deleting it");
			}
			if (deploymentId.equals(deployment.getProject().getProductionDeploymentId())) {
				throw ApiException.conflict("This is the production deployment. Promote another deployment first.");
			}
			String key = artifacts.findByDeploymentId(deploymentId).map(DeploymentArtifact::getStorageKey).orElse(null);
			deployments.delete(deployment);
			return key;
		});
		if (storageKey != null) {
			storage.delete(storageKey);
		}
		log.info("User {} deleted deployment {}", userId, deploymentId);
	}

	@Transactional(readOnly = true)
	public DeploymentResponse get(UUID userId, UUID deploymentId) {
		return mapper.toResponse(require(userId, deploymentId));
	}

	@Transactional(readOnly = true)
	public PageResponse<DeploymentResponse> list(UUID userId, UUID projectId, Pageable pageable) {
		projects.findByIdAndOwnerId(projectId, userId).orElseThrow(() -> ApiException.notFound("Project"));
		return PageResponse.of(deployments.findByProject(projectId, pageable), mapper::toResponse);
	}

	@Transactional(readOnly = true)
	public LogPage logs(UUID userId, UUID deploymentId, int afterSeq, int limit) {
		require(userId, deploymentId);
		List<LogLine> lines = logs
			.findByDeploymentIdAndSequenceGreaterThanOrderBySequence(deploymentId, afterSeq,
					PageRequest.of(0, limit + 1))
			.stream()
			.map(LogLine::of)
			.toList();
		boolean hasMore = lines.size() > limit;
		List<LogLine> page = hasMore ? lines.subList(0, limit) : lines;
		int lastSeq = page.isEmpty() ? afterSeq : page.get(page.size() - 1).seq();
		return new LogPage(page, lastSeq, hasMore);
	}

	/**
	 * Cancels a queued or running deployment. The conditional update is the decision; the
	 * pub/sub message just makes the worker stop its container promptly.
	 */
	public DeploymentResponse cancel(UUID userId, UUID deploymentId) {
		int updated = transactions.execute(status -> {
			require(userId, deploymentId);
			return deployments.finish(deploymentId, DeploymentStatus.CANCELLED, "Cancelled by user", Instant.now(),
					DeploymentStatus.ACTIVE);
		});
		if (updated == 0) {
			throw ApiException.conflict("Deployment has already finished");
		}
		events.publishStatus(deploymentId, DeploymentStatus.CANCELLED);
		events.publishCancel(deploymentId);
		log.info("User {} cancelled deployment {}", userId, deploymentId);
		return get(userId, deploymentId);
	}

	/**
	 * Makes an earlier successful deployment the production one again. Nothing is rebuilt:
	 * its artifact is still stored, so this only repoints the production hostname.
	 */
	@Transactional
	public DeploymentResponse rollback(UUID userId, UUID deploymentId) {
		Deployment deployment = require(userId, deploymentId);
		if (deployment.getStatus() != DeploymentStatus.READY
				|| artifacts.findByDeploymentId(deploymentId).isEmpty()) {
			throw ApiException.conflict("Only a successful deployment can be promoted to production");
		}
		Project project = deployment.getProject();
		if (deploymentId.equals(project.getProductionDeploymentId())) {
			throw ApiException.conflict("This deployment is already the production deployment");
		}
		hostingService.promote(project, deployment);
		log.info("User {} rolled production of project {} to deployment {}", userId, project.getId(),
				deploymentId);
		return mapper.toResponse(deployment);
	}

	private Deployment require(UUID userId, UUID deploymentId) {
		return deployments.findOwned(deploymentId, userId).orElseThrow(() -> ApiException.notFound("Deployment"));
	}

}
