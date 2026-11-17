package com.minivercel.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.minivercel.build.BuildEngine;
import com.minivercel.build.ContainerRuntime.ContainerSpec;
import com.minivercel.crypto.SecretCipher;
import com.minivercel.deployment.Deployment;
import com.minivercel.deployment.DeploymentArtifact;
import com.minivercel.deployment.DeploymentArtifactRepository;
import com.minivercel.deployment.DeploymentLog;
import com.minivercel.deployment.DeploymentLogRepository;
import com.minivercel.deployment.DeploymentStatus;
import com.minivercel.deployment.DomainRepository;
import com.minivercel.deployment.DomainType;
import com.minivercel.github.GithubAccount;
import com.minivercel.github.GithubAccountRepository;
import com.minivercel.project.ProjectRepository;
import com.minivercel.support.FakeContainerRuntime;
import com.minivercel.support.IntegrationTest;
import com.minivercel.user.UserRepository;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import tools.jackson.databind.JsonNode;

/**
 * Runs the real deployment pipeline (state machine, logs, artifact extraction, storage,
 * hostnames) with Docker replaced by {@link FakeContainerRuntime}.
 */
class DeploymentPipelineIntegrationTest extends IntegrationTest {

	private static final String VITE_PACKAGE = "{\"devDependencies\":{\"vite\":\"^5.0.0\"}}";

	@Autowired
	private DeploymentLogRepository logs;

	@Autowired
	private DeploymentArtifactRepository artifacts;

	@Autowired
	private DomainRepository domains;

	@Autowired
	private ProjectRepository projects;

	@Autowired
	private GithubAccountRepository githubAccounts;

	@Autowired
	private UserRepository users;

	@Autowired
	private SecretCipher cipher;

	private Deployment reload(UUID deploymentId) {
		return deployments.findById(deploymentId).orElseThrow();
	}

	private List<String> logLines(UUID deploymentId) {
		return logs.findByDeploymentIdOrderBySequence(deploymentId).stream().map(DeploymentLog::getMessage).toList();
	}

	private static Path artifactDir(String key) {
		return Path.of("target/test-artifacts", key);
	}

	@Test
	void staticSiteIsClonedStoredAndPublished() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		docker.outputFiles.put("css/site.css", "body{}");
		docker.outputFiles.put(".env", "SECRET=1");

		UUID deploymentId = deployNow(user, projectId);

		Deployment deployment = reload(deploymentId);
		assertThat(deployment.getStatus()).isEqualTo(DeploymentStatus.READY);
		assertThat(deployment.getCommitSha()).isEqualTo(FakeContainerRuntime.COMMIT_SHA);
		assertThat(deployment.getCommitMessage()).isEqualTo("Initial commit");
		assertThat(deployment.getFinishedAt()).isNotNull();

		// Static site: clone and inspect, no install or build container.
		assertThat(docker.steps()).containsExactly("clone", "inspect", "export");

		DeploymentArtifact artifact = artifacts.findByDeploymentId(deploymentId).orElseThrow();
		assertThat(artifact.getFileCount()).isEqualTo(2);
		assertThat(artifact.getChecksumSha256()).hasSize(64);
		Path dir = artifactDir(artifact.getStorageKey());
		assertThat(dir.resolve("index.html")).hasContent("<html><body>hello</body></html>");
		assertThat(dir.resolve("css/site.css")).exists();
		assertThat(dir.resolve(".env")).doesNotExist();

		// Its own hostname, plus the production alias because it is the first production build.
		assertThat(domains.findArtifactKeyByHostname(deployment.getUrlSlug() + ".mv.test"))
			.contains(artifact.getStorageKey());
		assertThat(domains.findByProjectIdAndType(projectId, DomainType.PRODUCTION)).isPresent();
		assertThat(projects.findById(projectId).orElseThrow().getProductionDeploymentId()).isEqualTo(deploymentId);

		assertThat(logLines(deploymentId)).contains("Detected framework: static site (no build)",
				"Deployment ready: http://" + deployment.getUrlSlug() + ".mv.test");
		assertThat(docker.removedVolumes).contains(BuildEngine.volumeName(deploymentId));
	}

	@Test
	void viteProjectInstallsAndBuildsInsideTheSandbox() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user, "octocat/vite-" + unique(), randomRepoId(), VITE_PACKAGE));
		docker.packageJson = VITE_PACKAGE;

		UUID deploymentId = deployNow(user, projectId);

		assertThat(reload(deploymentId).getStatus()).isEqualTo(DeploymentStatus.READY);
		assertThat(docker.steps()).containsExactly("clone", "inspect", "install", "build", "export");

		ContainerSpec install = docker.spec("install");
		ContainerSpec build = docker.spec("build");
		assertThat(install.network()).as("install needs the package registry").isTrue();
		assertThat(build.network()).as("the build runs offline").isFalse();
		assertThat(build.script()).isEqualTo("npm run build");
		for (ContainerSpec spec : List.of(install, build, docker.spec("inspect"), docker.spec("export"))) {
			assertThat(spec.user()).as(spec.name() + " runs unprivileged").isEqualTo("1000:1000");
			assertThat(spec.capabilities()).as(spec.name() + " keeps no capabilities").isEmpty();
		}
		assertThat(docker.spec("export").env()).containsEntry("MV_OUTPUT_DIR", "dist");
		assertThat(logLines(deploymentId)).contains("Detected framework: Vite", "Running build command: npm run build",
				"build ok");
	}

	@Test
	void githubTokenOnlyReachesTheCloneStepAndSecretsAreMaskedInLogs() throws Exception {
		TestUser user = register();
		githubAccounts.saveAndFlush(new GithubAccount(users.findById(user.id()).orElseThrow(), randomRepoId(),
				"octo-" + unique(), cipher.encrypt("gho_private_token_value"), "repo"));
		UUID projectId = id(createProject(user, "octocat/env-" + unique(), randomRepoId(), VITE_PACKAGE));
		call(user, put("/api/projects/" + projectId + "/env").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("key", "API_KEY", "value", "sk-live-123456"))), 200);
		docker.packageJson = VITE_PACKAGE;
		docker.buildOutput = List.of("using key sk-live-123456 for the build");

		UUID deploymentId = deployNow(user, projectId);

		assertThat(docker.spec("clone").env()).containsEntry("MV_GIT_TOKEN", "gho_private_token_value");
		for (String step : List.of("inspect", "install", "build", "export")) {
			assertThat(docker.spec(step).env().values()).as(step).doesNotContain("gho_private_token_value");
		}
		assertThat(docker.spec("build").env()).containsEntry("API_KEY", "sk-live-123456");
		assertThat(docker.spec("clone").env()).doesNotContainKey("API_KEY");

		List<String> lines = logLines(deploymentId);
		assertThat(lines).contains("using key *** for the build");
		assertThat(String.join("\n", lines)).doesNotContain("sk-live-123456");
	}

	@Test
	void failingBuildCommandFailsTheDeploymentAndPublishesNothing() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user, "octocat/broken-" + unique(), randomRepoId(), VITE_PACKAGE));
		docker.packageJson = VITE_PACKAGE;
		docker.buildExit = 1;
		docker.buildOutput = List.of("error TS2304: Cannot find name 'foo'");

		UUID deploymentId = deployNow(user, projectId);

		Deployment deployment = reload(deploymentId);
		assertThat(deployment.getStatus()).isEqualTo(DeploymentStatus.FAILED);
		assertThat(deployment.getErrorMessage()).isEqualTo("Build command failed with exit code 1");
		assertThat(deployment.getAttempt()).as("a user error is not retried").isEqualTo(1);
		assertThat(docker.steps()).doesNotContain("export");
		assertThat(artifacts.findByDeploymentId(deploymentId)).isEmpty();
		assertThat(artifactDir(deploymentId.toString())).doesNotExist();
		assertThat(domains.findArtifactKeyByHostname(deployment.getUrlSlug() + ".mv.test")).isEmpty();
		assertThat(projects.findById(projectId).orElseThrow().getProductionDeploymentId()).isNull();
		assertThat(logLines(deploymentId)).contains("error TS2304: Cannot find name 'foo'",
				"Error: Build command failed with exit code 1");
	}

	@Test
	void failingInstallFailsTheDeployment() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user, "octocat/deps-" + unique(), randomRepoId(), VITE_PACKAGE));
		docker.packageJson = VITE_PACKAGE;
		docker.installExit = 1;

		UUID deploymentId = deployNow(user, projectId);

		assertThat(reload(deploymentId).getErrorMessage()).isEqualTo("Dependency installation failed with exit code 1");
		assertThat(docker.steps()).doesNotContain("build");
	}

	@Test
	void missingBranchFailsAtClone() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		docker.cloneExit = 128;

		UUID deploymentId = deployNow(user, projectId);

		Deployment deployment = reload(deploymentId);
		assertThat(deployment.getStatus()).isEqualTo(DeploymentStatus.FAILED);
		assertThat(deployment.getErrorMessage()).startsWith("Could not clone the repository");
	}

	@Test
	void outputWithoutIndexHtmlIsRejected() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		docker.outputFiles = Map.of("readme.txt", "no site here");

		UUID deploymentId = deployNow(user, projectId);

		assertThat(reload(deploymentId).getErrorMessage()).isEqualTo("Build output has no index.html at its root");
		assertThat(artifactDir(deploymentId.toString())).doesNotExist();
	}

	@Test
	void pathTraversalInBuildOutputIsRejected() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		docker.extraEntries.add(new TarArchiveEntry("../../escaped.html"));

		UUID deploymentId = deployNow(user, projectId);

		assertThat(reload(deploymentId).getErrorMessage()).isEqualTo("Build output contains an unsafe file path");
		assertThat(Path.of("target/escaped.html")).doesNotExist();
		assertThat(Path.of("escaped.html")).doesNotExist();
	}

	@Test
	void symlinksInBuildOutputAreSkipped() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		TarArchiveEntry link = new TarArchiveEntry("passwd", TarConstants.LF_SYMLINK);
		link.setLinkName("/etc/passwd");
		docker.extraEntries.add(link);

		UUID deploymentId = deployNow(user, projectId);

		assertThat(reload(deploymentId).getStatus()).isEqualTo(DeploymentStatus.READY);
		String key = artifacts.findByDeploymentId(deploymentId).orElseThrow().getStorageKey();
		assertThat(Files.exists(artifactDir(key).resolve("passwd"))).isFalse();
		assertThat(logLines(deploymentId)).contains("Skipped passwd: links and special files are not published");
	}

	@Test
	void oversizedOutputIsRejected() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		docker.outputFiles.put("big.bin", "x".repeat(1024 * 1024 + 1));

		UUID deploymentId = deployNow(user, projectId);

		assertThat(reload(deploymentId).getErrorMessage()).isEqualTo("Build output is larger than the 1 MB limit");
		assertThat(artifactDir(deploymentId.toString())).doesNotExist();
	}

	@Test
	void timeoutFailsTheDeployment() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user, "octocat/slow-" + unique(), randomRepoId(), VITE_PACKAGE));
		docker.packageJson = VITE_PACKAGE;
		docker.timeoutOnStep = "build";

		UUID deploymentId = deployNow(user, projectId);

		Deployment deployment = reload(deploymentId);
		assertThat(deployment.getStatus()).isEqualTo(DeploymentStatus.FAILED);
		assertThat(deployment.getErrorMessage()).contains("time limit");
	}

	@Test
	void infrastructureErrorsAreRetriedThenGiveUp() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		docker.infrastructureFailure = new IOException("Cannot connect to the Docker daemon");

		UUID deploymentId = deployNow(user, projectId);
		Deployment afterFirst = reload(deploymentId);
		assertThat(afterFirst.getStatus()).as("handed back to the queue").isEqualTo(DeploymentStatus.QUEUED);
		assertThat(afterFirst.getAttempt()).isEqualTo(1);

		pipeline.run(deploymentId);
		assertThat(reload(deploymentId).getStatus()).isEqualTo(DeploymentStatus.QUEUED);

		pipeline.run(deploymentId);
		Deployment last = reload(deploymentId);
		assertThat(last.getStatus()).isEqualTo(DeploymentStatus.FAILED);
		assertThat(last.getAttempt()).isEqualTo(3);
		assertThat(last.getErrorMessage()).isEqualTo("Internal build error after 3 attempts");
	}

	@Test
	void infrastructureErrorRecoversOnRetry() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		docker.failOnStep = "clone";

		UUID deploymentId = deployNow(user, projectId);
		assertThat(reload(deploymentId).getStatus()).isEqualTo(DeploymentStatus.QUEUED);

		docker.failOnStep = null;
		pipeline.run(deploymentId);

		Deployment deployment = reload(deploymentId);
		assertThat(deployment.getStatus()).isEqualTo(DeploymentStatus.READY);
		assertThat(deployment.getAttempt()).isEqualTo(2);
		assertThat(logLines(deploymentId)).contains("Retrying (attempt 2 of 3)");
	}

	@Test
	void cancellingDuringTheBuildStopsItWithoutFailing() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user, "octocat/cancel-" + unique(), randomRepoId(), VITE_PACKAGE));
		docker.packageJson = VITE_PACKAGE;
		UUID deploymentId = queueDeployment(user, projectId);
		// The user presses Cancel while the build container is running; Docker then kills it.
		docker.hooks.put("build", spec -> deploymentService.cancel(user.id(), deploymentId));
		docker.buildExit = 137;

		pipeline.run(deploymentId);

		Deployment deployment = reload(deploymentId);
		assertThat(deployment.getStatus()).isEqualTo(DeploymentStatus.CANCELLED);
		assertThat(deployment.getErrorMessage()).isEqualTo("Cancelled by user");
		assertThat(artifacts.findByDeploymentId(deploymentId)).isEmpty();
		assertThat(logLines(deploymentId)).contains("Deployment cancelled");
	}

	@Test
	void aCancelledQueuedDeploymentIsNeverBuilt() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		UUID deploymentId = queueDeployment(user, projectId);
		deploymentService.cancel(user.id(), deploymentId);

		pipeline.run(deploymentId);

		assertThat(docker.runs).isEmpty();
		assertThat(reload(deploymentId).getStatus()).isEqualTo(DeploymentStatus.CANCELLED);
	}

	@Test
	void aDeploymentIsOnlyBuiltOnceEvenIfDeliveredTwice() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		UUID deploymentId = deployNow(user, projectId);
		int containers = docker.runs.size();

		pipeline.run(deploymentId);

		assertThat(docker.runs).hasSize(containers);
		assertThat(reload(deploymentId).getAttempt()).isEqualTo(1);
	}

	@Test
	void storedLogsArePagedBySequence() throws Exception {
		TestUser user = register();
		UUID deploymentId = deployNow(user, id(createProject(user)));

		JsonNode first = call(user, get("/api/deployments/" + deploymentId + "/logs?limit=2"), 200);
		assertThat(first.path("lines").size()).isEqualTo(2);
		assertThat(first.path("hasMore").asBoolean()).isTrue();

		int after = first.path("lastSeq").asInt();
		JsonNode rest = call(user, get("/api/deployments/" + deploymentId + "/logs?after=" + after), 200);
		assertThat(rest.path("lines").get(0).path("seq").asInt()).isEqualTo(after + 1);
		assertThat(rest.path("hasMore").asBoolean()).isFalse();
	}

}
