package com.minivercel.deployment;

import java.util.UUID;

import com.minivercel.common.PageResponse;
import com.minivercel.deployment.DeploymentDtos.DeployRequest;
import com.minivercel.deployment.DeploymentDtos.DeploymentResponse;
import com.minivercel.deployment.DeploymentDtos.LogPage;
import com.minivercel.security.CurrentUser;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@Tag(name = "Deployments")
public class DeploymentController {

	private final DeploymentService deploymentService;

	private final LogStreamService logStreamService;

	public DeploymentController(DeploymentService deploymentService, LogStreamService logStreamService) {
		this.deploymentService = deploymentService;
		this.logStreamService = logStreamService;
	}

	/** 202 Accepted: the build has been queued, not finished. */
	@PostMapping("/api/projects/{projectId}/deploy")
	@ResponseStatus(HttpStatus.ACCEPTED)
	DeploymentResponse deploy(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId,
			@Valid @RequestBody(required = false) DeployRequest request) {
		return deploymentService.deploy(CurrentUser.id(jwt), projectId, request);
	}

	@GetMapping("/api/projects/{projectId}/deployments")
	PageResponse<DeploymentResponse> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
				Sort.by(Sort.Direction.DESC, "queuedAt"));
		return deploymentService.list(CurrentUser.id(jwt), projectId, pageable);
	}

	@GetMapping("/api/deployments/{id}")
	DeploymentResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return deploymentService.get(CurrentUser.id(jwt), id);
	}

	/** Stored logs, paginated by sequence number. */
	@GetMapping("/api/deployments/{id}/logs")
	LogPage logs(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam(defaultValue = "0") int after,
			@RequestParam(defaultValue = "1000") int limit) {
		return deploymentService.logs(CurrentUser.id(jwt), id, Math.max(after, 0), Math.min(Math.max(limit, 1), 5000));
	}

	/** Live logs and status changes as Server-Sent Events. */
	@GetMapping(path = "/api/deployments/{id}/logs/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	SseEmitter stream(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
			@RequestHeader(name = "Last-Event-ID", required = false) String lastEventId) {
		int resumeAfter = 0;
		try {
			resumeAfter = lastEventId == null ? 0 : Math.max(Integer.parseInt(lastEventId.trim()), 0);
		}
		catch (NumberFormatException ignored) {
			// An unparseable id just means "from the beginning".
		}
		return logStreamService.stream(CurrentUser.id(jwt), id, resumeAfter);
	}

	@PostMapping("/api/deployments/{id}/cancel")
	DeploymentResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return deploymentService.cancel(CurrentUser.id(jwt), id);
	}

	@DeleteMapping("/api/deployments/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		deploymentService.delete(CurrentUser.id(jwt), id);
	}

	@PostMapping("/api/deployments/{id}/rollback")
	DeploymentResponse rollback(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return deploymentService.rollback(CurrentUser.id(jwt), id);
	}

}
