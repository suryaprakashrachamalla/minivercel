package com.minivercel.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import com.minivercel.crypto.SecretCipher;
import com.minivercel.deployment.DeploymentArtifactRepository;
import com.minivercel.envvar.EnvironmentVariableRepository;
import com.minivercel.support.IntegrationTest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import tools.jackson.databind.JsonNode;

class ProjectIntegrationTest extends IntegrationTest {

	@Autowired
	private EnvironmentVariableRepository envVars;

	@Autowired
	private DeploymentArtifactRepository artifacts;

	@Autowired
	private SecretCipher cipher;

	private String body(Object value) {
		return json.writeValueAsString(value);
	}

	@Test
	void importDetectsTheFrameworkFromPackageJson() throws Exception {
		TestUser user = register();

		JsonNode vite = createProject(user, "octocat/vite-" + unique(), randomRepoId(),
				"{\"devDependencies\":{\"vite\":\"^5.0.0\"}}");
		assertThat(vite.path("framework").asString()).isEqualTo("VITE");
		assertThat(vite.path("effectiveBuildCommand").asString()).isEqualTo("npm run build");
		assertThat(vite.path("effectiveOutputDirectory").asString()).isEqualTo("dist");

		JsonNode cra = createProject(user, "octocat/cra-" + unique(), randomRepoId(),
				"{\"dependencies\":{\"react-scripts\":\"5.0.1\"}}");
		assertThat(cra.path("framework").asString()).isEqualTo("CREATE_REACT_APP");
		assertThat(cra.path("effectiveOutputDirectory").asString()).isEqualTo("build");

		JsonNode plain = createProject(user);
		assertThat(plain.path("framework").asString()).isEqualTo("STATIC");
		assertThat(plain.path("productionBranch").asString()).isEqualTo("main");
		assertThat(plain.path("slug").asString()).matches("[a-z0-9-]+");
	}

	@Test
	void projectsAreInvisibleToOtherUsers() throws Exception {
		TestUser owner = register();
		TestUser stranger = register();
		UUID projectId = id(createProject(owner));
		String path = "/api/projects/" + projectId;

		// 404 rather than 403: a stranger cannot even learn that the project exists.
		call(stranger, get(path), 404);
		call(stranger, patch(path).contentType(MediaType.APPLICATION_JSON).content(body(Map.of("name", "stolen"))),
				404);
		call(stranger, delete(path), 404);
		call(stranger, post(path + "/deploy"), 404);
		call(stranger, get(path + "/deployments"), 404);
		call(stranger, get(path + "/env"), 404);
		call(stranger, put(path + "/env").contentType(MediaType.APPLICATION_JSON)
			.content(body(Map.of("key", "X", "value", "y"))), 404);
		assertThat(call(stranger, get("/api/projects"), 200).path("totalItems").asLong()).isZero();

		call(owner, get(path), 200);
		assertThat(call(owner, get("/api/projects"), 200).path("totalItems").asLong()).isEqualTo(1);
	}

	@Test
	void deploymentsOfAnotherUserAreInvisible() throws Exception {
		TestUser owner = register();
		TestUser stranger = register();
		UUID deploymentId = deployNow(owner, id(createProject(owner)));

		call(stranger, get("/api/deployments/" + deploymentId), 404);
		call(stranger, get("/api/deployments/" + deploymentId + "/logs"), 404);
		call(stranger, post("/api/deployments/" + deploymentId + "/cancel"), 404);
		call(stranger, post("/api/deployments/" + deploymentId + "/rollback"), 404);
	}

	@Test
	void projectNamesAreUniquePerOwner() throws Exception {
		TestUser user = register();
		String fullName = "octocat/dup-" + unique();
		stubRepository(fullName, randomRepoId(), null);
		Map<String, String> request = Map.of("name", "my-site", "repoFullName", fullName);

		JsonNode mine = call(user,
				post("/api/projects").contentType(MediaType.APPLICATION_JSON).content(body(request)), 201);
		call(user, post("/api/projects").contentType(MediaType.APPLICATION_JSON).content(body(request)), 409);

		// Another user may use the same name; the public slug (a hostname) is made unique.
		TestUser other = register();
		JsonNode theirs = call(other,
				post("/api/projects").contentType(MediaType.APPLICATION_JSON).content(body(request)), 201);
		assertThat(theirs.path("slug").asString()).startsWith("my-site")
			.isNotEqualTo(mine.path("slug").asString());
	}

	@Test
	void buildSettingsRejectPathTraversalAndOptionInjection() throws Exception {
		TestUser user = register();
		String fullName = "octocat/inputs-" + unique();
		stubRepository(fullName, randomRepoId(), null);

		for (Map<String, String> bad : new Map[] {
				Map.of("name", "a", "repoFullName", "../etc/passwd"),
				Map.of("name", "b", "repoFullName", fullName, "outputDirectory", "../../etc"),
				Map.of("name", "c", "repoFullName", fullName, "outputDirectory", "/etc"),
				Map.of("name", "d", "repoFullName", fullName, "productionBranch", "--upload-pack=evil"),
				Map.of("name", "e", "repoFullName", fullName, "buildCommand", "npm run build\nrm -rf /") }) {
			call(user, post("/api/projects").contentType(MediaType.APPLICATION_JSON).content(body(bad)), 400);
		}
	}

	@Test
	void buildSettingsCanBeChangedAndReset() throws Exception {
		TestUser user = register();
		JsonNode project = createProject(user);
		String path = "/api/projects/" + id(project);

		JsonNode updated = call(user, patch(path).contentType(MediaType.APPLICATION_JSON)
			.content(body(Map.of("buildCommand", "make site", "outputDirectory", "public"))), 200);
		assertThat(updated.path("effectiveBuildCommand").asString()).isEqualTo("make site");
		assertThat(updated.path("effectiveOutputDirectory").asString()).isEqualTo("public");

		JsonNode reset = call(user, patch(path).contentType(MediaType.APPLICATION_JSON)
			.content(body(Map.of("outputDirectory", ""))), 200);
		assertThat(reset.path("effectiveOutputDirectory").asString()).isEqualTo(".");
	}

	@Test
	void environmentVariablesAreEncryptedAndNeverReturned() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		String path = "/api/projects/" + projectId + "/env";

		JsonNode created = call(user, put(path).contentType(MediaType.APPLICATION_JSON)
			.content(body(Map.of("key", "API_TOKEN", "value", "super-secret-value"))), 200);
		assertThat(created.toString()).doesNotContain("super-secret-value");

		JsonNode listed = call(user, get(path), 200);
		assertThat(listed.size()).isEqualTo(1);
		assertThat(listed.get(0).path("key").asString()).isEqualTo("API_TOKEN");
		assertThat(listed.toString()).doesNotContain("super-secret-value");

		String stored = envVars.findByProjectIdAndKey(projectId, "API_TOKEN").orElseThrow().getValueEncrypted();
		assertThat(stored).doesNotContain("super-secret-value");
		assertThat(cipher.decrypt(stored)).isEqualTo("super-secret-value");

		call(user, put(path).contentType(MediaType.APPLICATION_JSON)
			.content(body(Map.of("key", "PATH", "value", "/evil"))), 400);
		call(user, put(path).contentType(MediaType.APPLICATION_JSON)
			.content(body(Map.of("key", "1BAD", "value", "x"))), 400);

		call(user, delete(path + "/API_TOKEN"), 204);
		assertThat(call(user, get(path), 200).size()).isZero();
	}

	@Test
	void deletingAProjectRemovesItsArtifactsFromStorage() throws Exception {
		TestUser user = register();
		UUID projectId = id(createProject(user));
		UUID deploymentId = deployNow(user, projectId);
		String key = artifacts.findByDeploymentId(deploymentId).orElseThrow().getStorageKey();
		Path artifactDir = Path.of("target/test-artifacts", key);
		assertThat(artifactDir.resolve("index.html")).exists();

		call(user, delete("/api/projects/" + projectId), 204);

		call(user, get("/api/projects/" + projectId), 404);
		assertThat(Files.exists(artifactDir)).isFalse();
		assertThat(deployments.findById(deploymentId)).isEmpty();
	}

}
