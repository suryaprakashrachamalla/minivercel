package com.minivercel.worker;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.minivercel.build.ArtifactExtractor.ArtifactInfo;
import com.minivercel.build.BuildEngine.Commit;
import com.minivercel.config.AppProperties;
import com.minivercel.deployment.Deployment;
import com.minivercel.deployment.DeploymentArtifact;
import com.minivercel.deployment.DeploymentArtifactRepository;
import com.minivercel.deployment.DeploymentEvents;
import com.minivercel.deployment.DeploymentLogRepository;
import com.minivercel.deployment.DeploymentRepository;
import com.minivercel.deployment.DeploymentStatus;
import com.minivercel.deployment.DeploymentType;
import com.minivercel.envvar.EnvVarService;
import com.minivercel.github.GithubAccountService;
import com.minivercel.hosting.HostingService;
import com.minivercel.project.Framework;
import com.minivercel.project.Project;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every database change the worker makes to a deployment. Each method is its own short
 * transaction; a build that runs for minutes must never hold one open.
 */
@Service
public class DeploymentStateService {

	private final DeploymentRepository deployments;

	private final DeploymentArtifactRepository artifacts;

	private final DeploymentLogRepository logs;

	private final DeploymentEvents events;

	private final HostingService hostingService;

	private final EnvVarService envVarService;

	private final GithubAccountService githubAccountService;

	private final AppProperties properties;

	public DeploymentStateService(DeploymentRepository deployments, DeploymentArtifactRepository artifacts,
			DeploymentLogRepository logs, DeploymentEvents events, HostingService hostingService,
			EnvVarService envVarService, GithubAccountService githubAccountService, AppProperties properties) {
		this.deployments = deployments;
		this.artifacts = artifacts;
		this.logs = logs;
		this.events = events;
		this.hostingService = hostingService;
		this.envVarService = envVarService;
		this.githubAccountService = githubAccountService;
		this.properties = properties;
	}

	/** Everything a build needs, read once so the pipeline never touches lazy entities. */
	public record BuildContext(UUID deploymentId, UUID projectId, String repoFullName, String branch, String ref,
			int attempt, Framework framework, String installCommand, String buildCommand, String outputDirectory,
			String githubToken, Map<String, String> env, int lastLogSequence, DeploymentType type,
			String rootDirectory, String nodeVersion, boolean useBuildCache) {

		public List<String> secrets() {
			List<String> secrets = new ArrayList<>(env.values());
			if (githubToken != null) {
				secrets.add(githubToken);
			}
			return secrets;
		}
	}

	/** The thrown signal for "this deployment is no longer ours": cancelled, deleted or finished. */
	public static class DeploymentCancelledException extends Exception {

		public DeploymentCancelledException() {
			super("Deployment was cancelled");
		}

	}

	/** QUEUED -> CLONING. False means another worker has it, or it was cancelled while queued. */
	@Transactional
	public boolean claim(UUID deploymentId) {
		boolean claimed = deployments.claim(deploymentId, Instant.now(), DeploymentStatus.QUEUED,
				DeploymentStatus.CLONING) == 1;
		if (claimed) {
			events.publishStatus(deploymentId, DeploymentStatus.CLONING);
		}
		return claimed;
	}

	@Transactional(readOnly = true)
	public BuildContext loadContext(UUID deploymentId) throws DeploymentCancelledException {
		Deployment deployment = deployments.findById(deploymentId).orElseThrow(DeploymentCancelledException::new);
		Project project = deployment.getProject();
		String ref = deployment.getCommitSha() != null ? deployment.getCommitSha() : deployment.getBranch();
		return new BuildContext(deploymentId, project.getId(), project.getRepoFullName(), deployment.getBranch(), ref,
				deployment.getAttempt(), project.getFramework(), project.getInstallCommand(),
				project.getBuildCommand(), project.getOutputDirectory(),
				githubAccountService.tokenFor(project.getOwner().getId()).orElse(null),
				envVarService.decryptedFor(project.getId(), deployment.getType()), logs.findMaxSequence(deploymentId),
				deployment.getType(), project.getRootDirectory(), project.getNodeVersion(),
				deployment.isUseBuildCache());
	}

	@Transactional
	public void advance(UUID deploymentId, DeploymentStatus status) throws DeploymentCancelledException {
		if (deployments.advance(deploymentId, status, Instant.now(), DeploymentStatus.RUNNING) == 0) {
			throw new DeploymentCancelledException();
		}
		events.publishStatus(deploymentId, status);
	}

	@Transactional
	public void recordCommit(UUID deploymentId, Commit commit, Framework detected) {
		deployments.findById(deploymentId).ifPresent(deployment -> {
			deployment.setCommit(commit.sha(), commit.message(), commit.author());
			if (deployment.getProject().getFramework() != detected) {
				deployment.getProject().setFramework(detected);
			}
		});
	}

	@Transactional
	public void heartbeat(UUID deploymentId) {
		deployments.heartbeat(deploymentId, Instant.now());
	}

	@Transactional(readOnly = true)
	public boolean isRunning(UUID deploymentId) {
		return deployments.findStatus(deploymentId).map(DeploymentStatus.RUNNING::contains).orElse(false);
	}

	/**
	 * UPLOADING -> READY, together with the artifact record and the hostnames, in one
	 * transaction: a deployment is never READY without something to serve, and never served
	 * without being READY.
	 *
	 * @return the public URL of the deployment
	 */
	@Transactional
	public String markReady(UUID deploymentId, String artifactKey, ArtifactInfo info)
			throws DeploymentCancelledException {
		if (deployments.finish(deploymentId, DeploymentStatus.READY, null, Instant.now(),
				DeploymentStatus.RUNNING) == 0) {
			throw new DeploymentCancelledException();
		}
		Deployment deployment = deployments.findById(deploymentId).orElseThrow(DeploymentCancelledException::new);
		Project project = deployment.getProject();
		artifacts.save(new DeploymentArtifact(deployment, artifactKey, info.sizeBytes(), info.fileCount(),
				info.checksumSha256()));
		hostingService.publish(project, deployment);
		if (deployment.getType() == DeploymentType.PRODUCTION && isNewestProduction(project, deployment)) {
			hostingService.promote(project, deployment);
		}
		return properties.hosting().urlFor(deployment.getUrlSlug());
	}

	/** Two builds can finish out of order; an older one must not replace a newer production. */
	private boolean isNewestProduction(Project project, Deployment candidate) {
		if (project.getProductionDeploymentId() == null) {
			return true;
		}
		return deployments.findById(project.getProductionDeploymentId())
			.map(current -> !current.getQueuedAt().isAfter(candidate.getQueuedAt()))
			.orElse(true);
	}

	public void announce(UUID deploymentId, DeploymentStatus status) {
		events.publishStatus(deploymentId, status);
	}

	@Transactional
	public boolean fail(UUID deploymentId, String message) {
		String error = message.length() > 1000 ? message.substring(0, 1000) : message;
		return deployments.finish(deploymentId, DeploymentStatus.FAILED, error, Instant.now(),
				DeploymentStatus.ACTIVE) == 1;
	}

	/** Gives a running deployment back to the queue. False if it was cancelled meanwhile. */
	@Transactional
	public boolean requeue(UUID deploymentId) {
		return deployments.requeue(deploymentId, DeploymentStatus.QUEUED, DeploymentStatus.RUNNING) == 1;
	}

}
