package com.minivercel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import com.minivercel.deployment.Deployment;
import com.minivercel.deployment.DeploymentArtifact;
import com.minivercel.deployment.DeploymentArtifactRepository;
import com.minivercel.deployment.DeploymentLog;
import com.minivercel.deployment.DeploymentLogRepository;
import com.minivercel.deployment.DeploymentStatus;
import com.minivercel.deployment.DeploymentTrigger;
import com.minivercel.deployment.DeploymentType;
import com.minivercel.deployment.Domain;
import com.minivercel.deployment.DomainRepository;
import com.minivercel.deployment.DomainType;
import com.minivercel.deployment.LogStream;
import com.minivercel.envvar.EnvironmentVariable;
import com.minivercel.envvar.EnvironmentVariableRepository;
import com.minivercel.github.GithubAccount;
import com.minivercel.github.GithubAccountRepository;
import com.minivercel.project.Framework;
import com.minivercel.project.Project;
import com.minivercel.project.ProjectRepository;
import com.minivercel.support.IntegrationTest;
import com.minivercel.user.User;
import com.minivercel.user.UserRepository;
import com.minivercel.webhook.WebhookDelivery;
import com.minivercel.webhook.WebhookDeliveryRepository;
import com.minivercel.webhook.WebhookDeliveryStatus;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Boots the whole application against real Postgres: Flyway runs the migrations, Hibernate
 * validates every entity against the resulting schema, and the tests below prove the
 * database-level constraints hold.
 */
class SchemaIntegrationTest extends IntegrationTest {

	@Autowired
	private UserRepository users;

	@Autowired
	private GithubAccountRepository githubAccounts;

	@Autowired
	private ProjectRepository projects;

	@Autowired
	private EnvironmentVariableRepository envVars;

	@Autowired
	private DeploymentLogRepository logs;

	@Autowired
	private DeploymentArtifactRepository artifacts;

	@Autowired
	private DomainRepository domains;

	@Autowired
	private WebhookDeliveryRepository deliveries;

	private static long repoIds = 1000;

	private User newUser() {
		return users.saveAndFlush(new User(uniqueId() + "@Example.com", "hash", "Test User"));
	}

	private Project newProject(User owner, String name) {
		return projects.saveAndFlush(new Project(owner, name, "p-" + uniqueId(), repoIds++, "octocat/" + name,
				"main", Framework.VITE));
	}

	private Deployment newDeployment(Project project) {
		return deployments.saveAndFlush(new Deployment(project, DeploymentType.PRODUCTION,
				DeploymentTrigger.MANUAL, "main", "d-" + uniqueId()));
	}

	private static String uniqueId() {
		return UUID.randomUUID().toString().substring(0, 12);
	}

	@Test
	void persistsEveryEntityInTheModel() {
		User user = newUser();
		githubAccounts.saveAndFlush(new GithubAccount(user, repoIds++, "octocat", "ciphertext", "repo"));
		Project project = newProject(user, "portfolio");
		envVars.saveAndFlush(new EnvironmentVariable(project, "VITE_API_URL", "ciphertext"));
		Deployment deployment = newDeployment(project);
		logs.saveAndFlush(new DeploymentLog(deployment.getId(), 1, LogStream.SYSTEM, "Cloning repository"));
		artifacts.saveAndFlush(new DeploymentArtifact(deployment, "artifacts/" + uniqueId(), 2048, 7,
				"a".repeat(64)));
		domains.saveAndFlush(new Domain(project, deployment, deployment.getUrlSlug() + ".localhost",
				DomainType.DEPLOYMENT));
		deliveries.saveAndFlush(new WebhookDelivery(uniqueId(), project.getId(), "push",
				WebhookDeliveryStatus.PROCESSED, deployment.getId()));
		project.setProductionDeploymentId(deployment.getId());
		projects.saveAndFlush(project);

		assertThat(users.findByEmail(user.getEmail())).isPresent();
		assertThat(user.getEmail()).isLowerCase();
		assertThat(deployments.findById(deployment.getId()).orElseThrow().getStatus())
			.isEqualTo(DeploymentStatus.QUEUED);
		assertThat(logs.findByDeploymentIdOrderBySequence(deployment.getId())).hasSize(1);
		assertThat(projects.findById(project.getId()).orElseThrow().getProductionDeploymentId())
			.isEqualTo(deployment.getId());
	}

	@Test
	void rejectsDuplicateProjectNameForSameOwner() {
		User user = newUser();
		newProject(user, "blog");

		assertThatThrownBy(() -> newProject(user, "blog")).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void allowsSameProjectNameForDifferentOwners() {
		newProject(newUser(), "docs");
		newProject(newUser(), "docs");
	}

	@Test
	void rejectsProjectSlugThatIsNotDnsSafe() {
		User user = newUser();

		assertThatThrownBy(() -> projects.saveAndFlush(new Project(user, "evil", "../Etc", repoIds++,
				"octocat/evil", "main", Framework.STATIC)))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsDuplicateEnvironmentVariableKey() {
		Project project = newProject(newUser(), "shop");
		envVars.saveAndFlush(new EnvironmentVariable(project, "API_KEY", "c1"));

		assertThatThrownBy(() -> envVars.saveAndFlush(new EnvironmentVariable(project, "API_KEY", "c2")))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsDuplicateLogSequenceWithinDeployment() {
		Deployment deployment = newDeployment(newProject(newUser(), "site"));
		logs.saveAndFlush(new DeploymentLog(deployment.getId(), 1, LogStream.STDOUT, "first"));

		assertThatThrownBy(
				() -> logs.saveAndFlush(new DeploymentLog(deployment.getId(), 1, LogStream.STDOUT, "again")))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsRedeliveredWebhook() {
		String deliveryId = uniqueId();
		deliveries.saveAndFlush(new WebhookDelivery(deliveryId, null, "push", WebhookDeliveryStatus.IGNORED, null));

		assertThatThrownBy(() -> deliveries
			.saveAndFlush(new WebhookDelivery(deliveryId, null, "push", WebhookDeliveryStatus.IGNORED, null)))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void deletingProjectRemovesItsDeploymentsAndLogs() {
		Project project = newProject(newUser(), "temp");
		Deployment deployment = newDeployment(project);
		logs.saveAndFlush(new DeploymentLog(deployment.getId(), 1, LogStream.SYSTEM, "line"));
		project.setProductionDeploymentId(deployment.getId());
		projects.saveAndFlush(project);

		projects.deleteById(project.getId());
		projects.flush();

		assertThat(deployments.findById(deployment.getId())).isEmpty();
		assertThat(logs.findByDeploymentIdOrderBySequence(deployment.getId())).isEmpty();
	}

}
