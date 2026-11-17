package com.minivercel.worker;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import com.minivercel.build.ArtifactExtractor.ArtifactInfo;
import com.minivercel.build.BuildEngine;
import com.minivercel.build.BuildEngine.Commit;
import com.minivercel.build.BuildFailedException;
import com.minivercel.build.ContainerRuntime.ContainerTimeoutException;
import com.minivercel.config.AppProperties;
import com.minivercel.deployment.DeploymentEvents;
import com.minivercel.deployment.DeploymentLogRepository;
import com.minivercel.deployment.DeploymentStatus;
import com.minivercel.deployment.DeploymentType;
import com.minivercel.project.Framework;
import com.minivercel.project.FrameworkDetector;
import com.minivercel.queue.DeploymentQueue;
import com.minivercel.storage.StorageProvider;
import com.minivercel.worker.DeploymentStateService.BuildContext;
import com.minivercel.worker.DeploymentStateService.DeploymentCancelledException;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Takes one deployment from QUEUED to READY (or FAILED / CANCELLED).
 *
 * Failure handling separates two cases. A {@link BuildFailedException} is the repository's
 * fault and final. Anything else (Docker hiccup, lost network, full disk) is ours: the
 * deployment goes back on the queue until the attempt limit is reached.
 */
@Component
public class DeploymentPipeline {

	private static final Logger log = LoggerFactory.getLogger(DeploymentPipeline.class);

	private final DeploymentStateService state;

	private final BuildEngine engine;

	private final FrameworkDetector frameworkDetector;

	private final StorageProvider storage;

	private final DeploymentQueue queue;

	private final DeploymentLogRepository logRepository;

	private final DeploymentEvents events;

	private final AppProperties properties;

	private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, runnable -> {
		Thread thread = new Thread(runnable, "deploy-ticker");
		thread.setDaemon(true);
		return thread;
	});

	public DeploymentPipeline(DeploymentStateService state, BuildEngine engine, FrameworkDetector frameworkDetector,
			StorageProvider storage, DeploymentQueue queue, DeploymentLogRepository logRepository,
			DeploymentEvents events, AppProperties properties) {
		this.state = state;
		this.engine = engine;
		this.frameworkDetector = frameworkDetector;
		this.storage = storage;
		this.queue = queue;
		this.logRepository = logRepository;
		this.events = events;
		this.properties = properties;
	}

	public void run(UUID deploymentId) {
		if (!state.claim(deploymentId)) {
			log.debug("Deployment {} is not claimable; skipping", deploymentId);
			return;
		}
		BuildContext context;
		try {
			context = state.loadContext(deploymentId);
		}
		catch (DeploymentCancelledException ex) {
			return;
		}
		catch (RuntimeException ex) {
			log.error("Could not load deployment {}", deploymentId, ex);
			finishFailed(deploymentId, "Internal error while preparing the build");
			return;
		}

		String artifactKey = deploymentId.toString();
		boolean published = false;
		ScheduledFuture<?> heartbeat = scheduler.scheduleWithFixedDelay(() -> safeHeartbeat(deploymentId), 15, 15,
				TimeUnit.SECONDS);
		try (DeploymentLogWriter out = new DeploymentLogWriter(deploymentId, context.lastLogSequence(),
				context.secrets(), logRepository, events, scheduler)) {
			try {
				String url = execute(context, artifactKey, out);
				published = true;
				out.system("Deployment ready: " + url);
				out.flush();
				state.announce(deploymentId, DeploymentStatus.READY);
				log.info("Deployment {} is ready at {}", deploymentId, url);
			}
			catch (DeploymentCancelledException ex) {
				out.system("Deployment cancelled");
				log.info("Deployment {} was cancelled", deploymentId);
			}
			catch (BuildFailedException | ContainerTimeoutException ex) {
				if (!state.isRunning(deploymentId)) {
					out.system("Deployment cancelled");
				}
				else {
					out.system("Error: " + ex.getMessage());
					out.flush();
					finishFailed(deploymentId, ex.getMessage());
					log.info("Deployment {} failed: {}", deploymentId, ex.getMessage());
				}
			}
			catch (InterruptedException ex) {
				// Worker shutdown: hand the job back untouched for another worker.
				Thread.currentThread().interrupt();
				out.system("Worker is shutting down; the deployment will be retried");
				out.flush();
				requeue(deploymentId);
			}
			catch (IOException | RuntimeException ex) {
				log.error("Deployment {} hit an infrastructure error on attempt {}", deploymentId, context.attempt(),
						ex);
				handleInfrastructureFailure(context, out);
			}
		}
		finally {
			heartbeat.cancel(false);
			engine.cleanup(deploymentId);
			if (!published) {
				storage.delete(artifactKey);
			}
		}
	}

	private String execute(BuildContext context, String artifactKey, DeploymentLogWriter out)
			throws IOException, InterruptedException, ContainerTimeoutException, BuildFailedException,
			DeploymentCancelledException {
		UUID id = context.deploymentId();
		if (context.attempt() > 1) {
			out.system("Retrying (attempt " + context.attempt() + " of " + properties.worker().maxAttempts() + ")");
		}
		String cacheVolume = context.useBuildCache()
				? BuildEngine.cacheVolumeName(context.projectId(), context.type() == DeploymentType.PRODUCTION) : null;
		BuildEngine.Workspace workspace = new BuildEngine.Workspace(context.rootDirectory(), context.nodeVersion(),
				cacheVolume);
		out.system("Cloning github.com/" + context.repoFullName() + " (" + context.branch() + ")");
		engine.prepare(id, cacheVolume, out::system);
		Optional<Commit> commit = engine.cloneRepository(id, context.repoFullName(), context.ref(),
				context.githubToken(), cacheVolume, out::output);
		if (commit.isEmpty()) {
			requireStillRunning(id);
			throw new BuildFailedException("Could not clone the repository. Check that the branch '"
					+ context.branch() + "' exists and that the repository is accessible.");
		}
		out.system("Checked out commit " + commit.get().sha().substring(0, 7) + ": " + commit.get().message());
		if (context.rootDirectory() != null) {
			out.system("Root directory: " + context.rootDirectory());
		}

		String packageJson = engine.readPackageJson(id, workspace);
		Framework framework = frameworkDetector.detect(packageJson);
		state.recordCommit(id, commit.get(), framework);
		String buildCommand = context.buildCommand() != null ? context.buildCommand()
				: FrameworkDetector.defaultBuildCommand(framework);
		String outputDirectory = context.outputDirectory() != null ? context.outputDirectory()
				: frameworkDetector.outputDirectory(framework, packageJson);
		out.system("Detected framework: " + describe(framework));

		boolean usesNode = packageJson != null;
		if (usesNode) {
			out.system("Node.js " + context.nodeVersion() + " · build cache "
					+ (cacheVolume != null ? "enabled" : "skipped for this deployment"));
			engine.ensureNodeImage(context.nodeVersion(), out::system);
			advance(id, DeploymentStatus.INSTALLING, out);
			out.system("Installing dependencies"
					+ (context.installCommand() != null ? ": " + context.installCommand() : ""));
			int installExit = engine.install(id, context.installCommand(), context.env(), workspace, out::output);
			if (installExit != 0) {
				requireStillRunning(id);
				throw new BuildFailedException("Dependency installation failed with exit code " + installExit);
			}
		}

		advance(id, DeploymentStatus.BUILDING, out);
		if (usesNode && buildCommand != null) {
			out.system("Running build command: " + buildCommand);
			int buildExit = engine.build(id, buildCommand, context.env(), workspace, out::output);
			if (buildExit != 0) {
				requireStillRunning(id);
				throw new BuildFailedException("Build command failed with exit code " + buildExit);
			}
		}
		else {
			out.system("No build step required");
		}

		advance(id, DeploymentStatus.UPLOADING, out);
		out.system("Collecting build output from '" + outputDirectory + "'");
		ArtifactInfo info;
		try {
			info = engine.export(id, outputDirectory, workspace, artifactKey, out::system);
		}
		catch (BuildFailedException ex) {
			String hint = framework.outputHint();
			if (hint != null && ex.getMessage().startsWith("Output directory")) {
				throw new BuildFailedException(ex.getMessage() + ". " + hint);
			}
			throw ex;
		}
		out.system("Stored " + info.fileCount() + " files (" + formatSize(info.sizeBytes()) + ")");
		out.flush();
		return state.markReady(id, artifactKey, info);
	}

	/** Flushes pending log lines first, so viewers see a step's output before the next status. */
	private void advance(UUID id, DeploymentStatus status, DeploymentLogWriter out)
			throws DeploymentCancelledException {
		out.flush();
		state.advance(id, status);
	}

	/** A killed container looks like a failed command; check whether it was really a cancel. */
	private void requireStillRunning(UUID deploymentId) throws DeploymentCancelledException {
		if (!state.isRunning(deploymentId)) {
			throw new DeploymentCancelledException();
		}
	}

	private void handleInfrastructureFailure(BuildContext context, DeploymentLogWriter out) {
		UUID id = context.deploymentId();
		int maxAttempts = properties.worker().maxAttempts();
		if (context.attempt() < maxAttempts) {
			out.system("The build infrastructure hit an error; retrying shortly");
			out.flush();
			requeue(id);
		}
		else {
			out.system("Error: the build infrastructure failed " + maxAttempts + " times; giving up");
			out.flush();
			finishFailed(id, "Internal build error after " + maxAttempts + " attempts");
		}
	}

	private void requeue(UUID deploymentId) {
		try {
			if (state.requeue(deploymentId)) {
				state.announce(deploymentId, DeploymentStatus.QUEUED);
				queue.enqueue(deploymentId);
			}
		}
		catch (RuntimeException ex) {
			log.error("Could not requeue deployment {}; the sweeper will recover it", deploymentId, ex);
		}
	}

	private void finishFailed(UUID deploymentId, String message) {
		try {
			if (state.fail(deploymentId, message)) {
				state.announce(deploymentId, DeploymentStatus.FAILED);
			}
		}
		catch (RuntimeException ex) {
			log.error("Could not mark deployment {} as failed; the sweeper will recover it", deploymentId, ex);
		}
	}

	private void safeHeartbeat(UUID deploymentId) {
		try {
			state.heartbeat(deploymentId);
		}
		catch (RuntimeException ex) {
			log.warn("Heartbeat failed for deployment {}: {}", deploymentId, ex.getMessage());
		}
	}

	private static String describe(Framework framework) {
		return framework == Framework.STATIC ? "static site (no build)" : framework.label();
	}

	private static String formatSize(long bytes) {
		return bytes < 1024 * 1024 ? String.format("%.1f kB", bytes / 1024.0)
				: String.format("%.1f MB", bytes / (1024.0 * 1024.0));
	}

	@PreDestroy
	void shutdown() {
		scheduler.shutdownNow();
	}

}
