package com.minivercel.support;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.minivercel.TestcontainersConfiguration;
import com.minivercel.deployment.DeploymentRepository;
import com.minivercel.deployment.DeploymentService;
import com.minivercel.github.GithubClient;
import com.minivercel.github.GithubDtos.GhRepo;
import com.minivercel.worker.DeploymentPipeline;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base for tests that boot the whole application against real PostgreSQL and Redis
 * (Testcontainers). Every subclass shares one Spring context, so the containers start once.
 *
 * GitHub is a Mockito mock and Docker is {@link FakeContainerRuntime}; everything else is the
 * production code path, driven over HTTP through MockMvc.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, IntegrationTest.FakeDockerConfig.class })
public abstract class IntegrationTest {

	@TestConfiguration(proxyBeanMethods = false)
	static class FakeDockerConfig {

		@Bean
		@Primary
		FakeContainerRuntime fakeContainerRuntime() {
			return new FakeContainerRuntime();
		}

	}

	@MockitoBean
	protected GithubClient github;

	@Autowired
	protected MockMvc mvc;

	@Autowired
	protected JsonMapper json;

	@Autowired
	protected FakeContainerRuntime docker;

	@Autowired
	protected DeploymentPipeline pipeline;

	@Autowired
	protected DeploymentService deploymentService;

	@Autowired
	protected DeploymentRepository deployments;

	@BeforeEach
	void resetFakeDocker() {
		docker.reset();
	}

	/** A registered user and their bearer token. */
	protected record TestUser(UUID id, String email, String token) {

		public String bearer() {
			return "Bearer " + token;
		}
	}

	protected static String unique() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	protected TestUser register() throws Exception {
		String email = "user-" + unique() + "@example.com";
		JsonNode body = call(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(
					Map.of("email", email, "password", "correct-horse-battery", "displayName", "Test User"))),
				201);
		return new TestUser(UUID.fromString(body.path("user").path("id").asString()), email,
				body.path("accessToken").asString());
	}

	/** Performs a request, asserts the status code, and returns the JSON body (or null). */
	protected JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
		String content = mvc.perform(request).andExpect(status().is(expectedStatus)).andReturn().getResponse()
			.getContentAsString();
		return content.isEmpty() ? null : json.readTree(content);
	}

	protected JsonNode call(TestUser user, MockHttpServletRequestBuilder request, int expectedStatus)
			throws Exception {
		return call(request.header("Authorization", user.bearer()), expectedStatus);
	}

	protected static long randomRepoId() {
		return ThreadLocalRandom.current().nextLong(1_000_000, Long.MAX_VALUE);
	}

	/** Makes GitHub answer for a public repository; packageJson null means a plain static site. */
	protected GhRepo stubRepository(String fullName, long repoId, String packageJson) {
		String[] parts = fullName.split("/");
		GhRepo repo = new GhRepo(repoId, parts[1], fullName, false, "main", null, null);
		when(github.getRepository(any(), eq(parts[0]), eq(parts[1]))).thenReturn(repo);
		when(github.getFile(any(), eq(parts[0]), eq(parts[1]), eq("package.json"), any())).thenReturn(packageJson);
		return repo;
	}

	/** Imports a (stubbed) public GitHub repository as a project, through the API. */
	protected JsonNode createProject(TestUser user) throws Exception {
		return createProject(user, "octocat/site-" + unique(), randomRepoId(), null);
	}

	protected JsonNode createProject(TestUser user, String fullName, long repoId, String packageJson)
			throws Exception {
		stubRepository(fullName, repoId, packageJson);
		return call(user, post("/api/projects").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("name", "project-" + unique(), "repoFullName", fullName))), 201);
	}

	protected static UUID id(JsonNode node) {
		return UUID.fromString(node.path("id").asString());
	}

	/** Clicks Deploy through the API and returns the queued deployment's id. */
	protected UUID queueDeployment(TestUser user, UUID projectId) throws Exception {
		return id(call(user, post("/api/projects/" + projectId + "/deploy"), 202));
	}

	/** Queues a deployment and runs it through the real pipeline with the current fake Docker scenario. */
	protected UUID deployNow(TestUser user, UUID projectId) throws Exception {
		UUID deploymentId = queueDeployment(user, projectId);
		pipeline.run(deploymentId);
		return deploymentId;
	}

}
