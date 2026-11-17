package com.minivercel.dashboard;

import java.util.List;
import java.util.UUID;

import com.minivercel.deployment.DeploymentArtifactRepository;
import com.minivercel.deployment.DeploymentDtos.DeploymentResponse;
import com.minivercel.deployment.DeploymentMapper;
import com.minivercel.deployment.DeploymentRepository;
import com.minivercel.deployment.DeploymentStatus;
import com.minivercel.project.ProjectRepository;
import com.minivercel.security.CurrentUser;

import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Dashboard")
public class DashboardController {

	private final ProjectRepository projects;

	private final DeploymentRepository deployments;

	private final DeploymentArtifactRepository artifacts;

	private final DeploymentMapper mapper;

	public DashboardController(ProjectRepository projects, DeploymentRepository deployments,
			DeploymentArtifactRepository artifacts, DeploymentMapper mapper) {
		this.projects = projects;
		this.deployments = deployments;
		this.artifacts = artifacts;
		this.mapper = mapper;
	}

	public record DashboardResponse(long projects, long deployments, long activeDeployments,
			long successfulDeployments, long failedDeployments, long storageBytes,
			List<DeploymentResponse> recentDeployments) {
	}

	@GetMapping("/api/dashboard")
	@Transactional(readOnly = true)
	public DashboardResponse dashboard(@AuthenticationPrincipal Jwt jwt) {
		UUID userId = CurrentUser.id(jwt);
		return new DashboardResponse(projects.countByOwnerId(userId), deployments.countByOwner(userId),
				deployments.countByOwnerAndStatusIn(userId, DeploymentStatus.ACTIVE),
				deployments.countByOwnerAndStatusIn(userId, List.of(DeploymentStatus.READY)),
				deployments.countByOwnerAndStatusIn(userId, List.of(DeploymentStatus.FAILED)),
				artifacts.sumSizeByOwner(userId),
				deployments.findRecentByOwner(userId, PageRequest.of(0, 20)).stream().map(mapper::toResponse).toList());
	}

}
