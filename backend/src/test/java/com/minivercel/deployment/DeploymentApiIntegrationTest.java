package com.minivercel.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.minivercel.queue.DeploymentQueue;
import com.minivercel.support.IntegrationTest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;

import tools.jackson.databind.JsonNode;

class DeploymentApiIntegrationTest extends IntegrationTest {

	@Autowired
	private StringRedisTemplate redis;

	@Autowired
	private DeploymentArtifactRepository artifacts;

	private boolean isOnQueue(UUID deploymentId) {
		List<MapRecord<String, Object, Object>> records = redis.opsForStream()
			.range(DeploymentQueue.STREAM, Range.unbounded());
		return records != null && records.stream()
			.anyMatch(record -> deploymentId.toString().equals(record.getValue().get(DeploymentQueue.FIELD)));
	}

	private String artifactKey(UUID deploymentId) {
		return artifacts.findByDeploymentId(deploymentId).orElseThrow().getStorageKey();
	}

	/** What Nginx asks before serving a deployed site: which artifact answers this Host header? */
	private String resolve(String host) throws Exception {
		var result = mvc.perform(get("/internal/hosting/resolve").header("X-Site-Host", host)).andReturn();
		return result.getResponse().getStatus() == 204 ? result.getResponse().getHeader("X-Artifact-Key") : null;
	}

	@Test
	void deployReturnsImmediatelyWithAQueuedDeploymentOnTheJobQueue() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));

		JsonNode deployment = call(user, post("/api/projects/" + projectId + "/deploy"), 202);

		assertThat(deployment.path("status").asString()).isEqualTo("QUEUED");
		assertThat(deployment.path("type").asString()).isEqualTo("PRODUCTION");
		assertThat(deployment.path("trigger").asString()).isEqualTo("MANUAL");
		assertThat(deployment.path("branch").asString()).isEqualTo("main");
		assertThat(isOnQueue(id(deployment))).isTrue();
		assertThat(docker.runs).as("the API never builds").isEmpty();
	}

	@Test
	void deployingAnotherBranchCreatesAPreview() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));

		JsonNode preview = call(user, post("/api/projects/" + projectId + "/deploy")
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("branch", "feature/login"))), 202);
		assertThat(preview.path("type").asString()).isEqualTo("PREVIEW");

		pipeline.run(id(preview));
		JsonNode project = call(user, get("/api/projects/" + projectId), 200);
		assertThat(project.path("productionDeploymentId").isNull()).as("a preview never goes live").isTrue();

		call(user, post("/api/projects/" + projectId + "/deploy").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("branch", "-x"))), 400);
	}

	@Test
	void aNewerDeploymentSupersedesOneStillWaitingInTheQueue() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		UUID older = queueDeployment(user, projectId);

		UUID newer = queueDeployment(user, projectId);

		assertThat(deployments.findById(older).orElseThrow().getStatus()).isEqualTo(DeploymentStatus.CANCELLED);
		assertThat(deployments.findById(newer).orElseThrow().getStatus()).isEqualTo(DeploymentStatus.QUEUED);
	}

	@Test
	void cancelOnlyWorksOnActiveDeployments() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		UUID queued = queueDeployment(user, projectId);

		JsonNode cancelled = call(user, post("/api/deployments/" + queued + "/cancel"), 200);
		assertThat(cancelled.path("status").asString()).isEqualTo("CANCELLED");
		call(user, post("/api/deployments/" + queued + "/cancel"), 409);

		UUID finished = deployNow(user, projectId);
		call(user, post("/api/deployments/" + finished + "/cancel"), 409);
	}

	@Test
	void historyListsDeploymentsNewestFirstWithCommitAndDuration() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		UUID first = deployNow(user, projectId);
		UUID second = deployNow(user, projectId);

		JsonNode page = call(user, get("/api/projects/" + projectId + "/deployments"), 200);

		assertThat(page.path("totalItems").asLong()).isEqualTo(2);
		JsonNode newest = page.path("items").get(0);
		assertThat(id(newest)).isEqualTo(second);
		assertThat(id(page.path("items").get(1))).isEqualTo(first);
		assertThat(newest.path("commitSha").asString()).hasSize(40);
		assertThat(newest.path("durationMs").isNumber()).isTrue();
		assertThat(newest.path("production").asBoolean()).isTrue();
		assertThat(newest.path("url").asString()).startsWith("http://").endsWith(".mv.test");
	}

	@Test
	void hostnamesResolveToTheRightArtifact() throws Exception {
		TestUser user = register();
		JsonNode project = createProject(user);
		UUID deploymentId = deployNow(user, id(project));
		Deployment deployment = deployments.findById(deploymentId).orElseThrow();
		String key = artifactKey(deploymentId);

		assertThat(resolve(deployment.getUrlSlug() + ".mv.test")).isEqualTo(key);
		// Production alias, with a port and mixed case as browsers may send it.
		assertThat(resolve(project.path("slug").asString().toUpperCase() + ".MV.TEST:8088")).isEqualTo(key);

		mvc.perform(get("/internal/hosting/resolve").header("X-Site-Host", "nope-" + unique() + ".mv.test"))
			.andExpect(status().isForbidden());
		mvc.perform(get("/internal/hosting/resolve")).andExpect(status().isForbidden());
		mvc.perform(get("/internal/hosting/resolve").header("X-Site-Host", deployment.getUrlSlug() + ".mv.test"))
			.andExpect(header().string("X-Artifact-Key", key));
	}

	@Test
	void failedDeploymentsGetNoHostname() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		docker.cloneExit = 1;
		UUID deploymentId = deployNow(user, projectId);

		String slug = deployments.findById(deploymentId).orElseThrow().getUrlSlug();
		assertThat(resolve(slug + ".mv.test")).isNull();
	}

	@Test
	void newProductionDeploymentMovesTheAliasAndRollbackMovesItBack() throws Exception {
		TestUser user = register();
		JsonNode project = createProject(user);
		UUID projectId = id(project);
		String productionHost = project.path("slug").asString() + ".mv.test";

		UUID v1 = deployNow(user, projectId);
		assertThat(resolve(productionHost)).isEqualTo(artifactKey(v1));

		docker.outputFiles.put("index.html", "<html>v2</html>");
		UUID v2 = deployNow(user, projectId);
		assertThat(resolve(productionHost)).isEqualTo(artifactKey(v2));

		JsonNode rolledBack = call(user, post("/api/deployments/" + v1 + "/rollback"), 200);
		assertThat(rolledBack.path("production").asBoolean()).isTrue();
		assertThat(resolve(productionHost)).as("production serves v1 again").isEqualTo(artifactKey(v1));
		JsonNode after = call(user, get("/api/projects/" + projectId), 200);
		assertThat(after.path("productionDeploymentId").asString()).isEqualTo(v1.toString());

		// Rollback rebuilt nothing, and both immutable URLs still serve their own build.
		assertThat(docker.runs.stream().filter(spec -> spec.name().endsWith("-clone"))).hasSize(2);
		String v2Slug = deployments.findById(v2).orElseThrow().getUrlSlug();
		assertThat(resolve(v2Slug + ".mv.test")).isEqualTo(artifactKey(v2));

		call(user, post("/api/deployments/" + v1 + "/rollback"), 409);
	}

	@Test
	void onlySuccessfulDeploymentsCanBeRolledBackTo() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		deployNow(user, projectId);
		docker.buildExit = 2;
		docker.packageJson = "{\"devDependencies\":{\"vite\":\"5\"}}";
		UUID failed = deployNow(user, projectId);
		UUID queued = queueDeployment(user, projectId);

		call(user, post("/api/deployments/" + failed + "/rollback"), 409);
		call(user, post("/api/deployments/" + queued + "/rollback"), 409);
	}

	@Test
	void dashboardSummarisesTheUsersOwnActivity() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		deployNow(user, projectId);

		JsonNode dashboard = call(user, get("/api/dashboard"), 200);

		assertThat(dashboard.toString()).contains(projectId.toString());
		assertThat(call(register(), get("/api/dashboard"), 200).toString()).doesNotContain(projectId.toString());
	}

}
