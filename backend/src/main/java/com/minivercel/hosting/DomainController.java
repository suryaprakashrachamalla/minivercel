package com.minivercel.hosting;

import java.util.List;
import java.util.UUID;

import com.minivercel.analytics.AnalyticsService;
import com.minivercel.analytics.AnalyticsService.Report;
import com.minivercel.hosting.DomainService.DomainResponse;
import com.minivercel.project.ProjectService;
import com.minivercel.security.CurrentUser;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Domains and analytics")
public class DomainController {

	private final DomainService domains;

	private final AnalyticsService analytics;

	private final ProjectService projects;

	public DomainController(DomainService domains, AnalyticsService analytics, ProjectService projects) {
		this.domains = domains;
		this.analytics = analytics;
		this.projects = projects;
	}

	public record AddDomainRequest(@NotBlank @Size(max = 253) String hostname) {
	}

	@GetMapping("/api/projects/{projectId}/domains")
	List<DomainResponse> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId) {
		return domains.list(CurrentUser.id(jwt), projectId);
	}

	@PostMapping("/api/projects/{projectId}/domains")
	@ResponseStatus(HttpStatus.CREATED)
	DomainResponse add(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId,
			@Valid @RequestBody AddDomainRequest request) {
		return domains.add(CurrentUser.id(jwt), projectId, request.hostname());
	}

	@PostMapping("/api/projects/{projectId}/domains/{domainId}/verify")
	DomainResponse verify(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId, @PathVariable UUID domainId) {
		return domains.verify(CurrentUser.id(jwt), projectId, domainId);
	}

	@DeleteMapping("/api/projects/{projectId}/domains/{domainId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId, @PathVariable UUID domainId) {
		domains.remove(CurrentUser.id(jwt), projectId, domainId);
	}

	/** Web Analytics for the project's sites over the last 1 to 30 days. */
	@GetMapping("/api/projects/{projectId}/analytics")
	Report analytics(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId,
			@RequestParam(defaultValue = "7") int days) {
		projects.require(CurrentUser.id(jwt), projectId);
		return analytics.report(projectId, Math.min(Math.max(days, 1), 30));
	}

}
