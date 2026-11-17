package com.minivercel.project;

import java.util.UUID;

import com.minivercel.common.PageResponse;
import com.minivercel.project.ProjectDtos.CreateProjectRequest;
import com.minivercel.project.ProjectDtos.ProjectResponse;
import com.minivercel.project.ProjectDtos.ProtectionRequest;
import com.minivercel.project.ProjectDtos.UpdateProjectRequest;
import com.minivercel.security.CurrentUser;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projects")
@Tag(name = "Projects")
public class ProjectController {

	private final ProjectService projectService;

	public ProjectController(ProjectService projectService) {
		this.projectService = projectService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ProjectResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateProjectRequest request) {
		return projectService.create(CurrentUser.id(jwt), request);
	}

	@GetMapping
	PageResponse<ProjectResponse> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
				Sort.by(Sort.Direction.DESC, "createdAt"));
		return projectService.list(CurrentUser.id(jwt), pageable);
	}

	@GetMapping("/{id}")
	ProjectResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return projectService.get(CurrentUser.id(jwt), id);
	}

	@PatchMapping("/{id}")
	ProjectResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
			@Valid @RequestBody UpdateProjectRequest request) {
		return projectService.update(CurrentUser.id(jwt), id, request);
	}

	@PutMapping("/{id}/protection")
	ProjectResponse protection(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
			@Valid @RequestBody ProtectionRequest request) {
		return projectService.setProtection(CurrentUser.id(jwt), id, request.protection(), request.password());
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		projectService.delete(CurrentUser.id(jwt), id);
	}

}
