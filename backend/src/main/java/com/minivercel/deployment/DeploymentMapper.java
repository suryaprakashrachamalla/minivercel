package com.minivercel.deployment;

import java.time.Duration;

import com.minivercel.config.AppProperties;
import com.minivercel.deployment.DeploymentDtos.DeploymentResponse;
import com.minivercel.project.Project;

import org.springframework.stereotype.Component;

@Component
public class DeploymentMapper {

	private final AppProperties properties;

	public DeploymentMapper(AppProperties properties) {
		this.properties = properties;
	}

	/** Must be called inside a transaction: reads the deployment's project. */
	public DeploymentResponse toResponse(Deployment deployment) {
		Project project = deployment.getProject();
		Long durationMs = (deployment.getStartedAt() != null && deployment.getFinishedAt() != null)
				? Duration.between(deployment.getStartedAt(), deployment.getFinishedAt()).toMillis() : null;
		// A URL is only handed out once it actually serves something.
		String url = deployment.getStatus() == DeploymentStatus.READY
				? properties.hosting().urlFor(deployment.getUrlSlug()) : null;
		return new DeploymentResponse(deployment.getId(), project.getId(), project.getName(), deployment.getStatus(),
				deployment.getType(), deployment.getTrigger(), deployment.getBranch(), deployment.getCommitSha(),
				deployment.getCommitMessage(), deployment.getCommitAuthor(), url,
				deployment.getId().equals(project.getProductionDeploymentId()), deployment.getAttempt(),
				deployment.getErrorMessage(), deployment.getQueuedAt(), deployment.getStartedAt(),
				deployment.getFinishedAt(), durationMs);
	}

}
