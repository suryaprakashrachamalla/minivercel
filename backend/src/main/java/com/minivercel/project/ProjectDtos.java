package com.minivercel.project;

import java.time.Instant;
import java.util.UUID;

import com.minivercel.deployment.DeploymentDtos.DeploymentResponse;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class ProjectDtos {

	private ProjectDtos() {
	}

	public record CreateProjectRequest(
			@NotBlank @Size(max = 100) String name,
			@NotBlank @Size(max = 201) String repoFullName,
			@Size(max = 255) String productionBranch,
			@Size(max = 500) String installCommand,
			@Size(max = 500) String buildCommand,
			@Size(max = 255) String outputDirectory,
			@Size(max = 255) String rootDirectory,
			@Size(max = 4) String nodeVersion) {

		public CreateProjectRequest(String name, String repoFullName, String productionBranch, String installCommand,
				String buildCommand, String outputDirectory) {
			this(name, repoFullName, productionBranch, installCommand, buildCommand, outputDirectory, null, null);
		}
	}

	/** Null fields are left unchanged; a blank command or directory resets it to the default. */
	public record UpdateProjectRequest(
			@Size(min = 1, max = 100) String name,
			@Size(max = 255) String productionBranch,
			@Size(max = 500) String installCommand,
			@Size(max = 500) String buildCommand,
			@Size(max = 255) String outputDirectory,
			@Size(max = 255) String rootDirectory,
			@Size(max = 4) String nodeVersion) {
	}

	/** password is required when turning protection on, optional when only changing the scope. */
	public record ProtectionRequest(Protection protection, @Size(max = 200) String password) {
	}

	public record ProjectResponse(UUID id, String name, String slug, String repoFullName, String productionBranch,
			Framework framework, String installCommand, String buildCommand, String outputDirectory,
			String effectiveBuildCommand, String effectiveOutputDirectory, boolean autoDeploy, String productionUrl,
			UUID productionDeploymentId, DeploymentResponse latestDeployment, String rootDirectory, String nodeVersion,
			Protection protection, Instant createdAt, Instant updatedAt) {
	}

}
