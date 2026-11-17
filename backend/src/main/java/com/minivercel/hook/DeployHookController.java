package com.minivercel.hook;

import java.util.List;
import java.util.UUID;

import com.minivercel.hook.DeployHookService.HookResponse;
import com.minivercel.hook.DeployHookService.TriggerResponse;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Deploy hooks")
public class DeployHookController {

	private final DeployHookService service;

	public DeployHookController(DeployHookService service) {
		this.service = service;
	}

	public record CreateHookRequest(@NotBlank @Size(max = 100) String name, @Size(max = 255) String branch) {
	}

	@GetMapping("/api/projects/{projectId}/deploy-hooks")
	List<HookResponse> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId) {
		return service.list(CurrentUser.id(jwt), projectId);
	}

	@PostMapping("/api/projects/{projectId}/deploy-hooks")
	@ResponseStatus(HttpStatus.CREATED)
	HookResponse create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId,
			@Valid @RequestBody CreateHookRequest request) {
		return service.create(CurrentUser.id(jwt), projectId, request.name(), request.branch());
	}

	@DeleteMapping("/api/projects/{projectId}/deploy-hooks/{hookId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId, @PathVariable UUID hookId) {
		service.delete(CurrentUser.id(jwt), projectId, hookId);
	}

	/** Public trigger: the token in the URL is the credential. GET is accepted for simple cron tools. */
	@RequestMapping(path = "/api/deploy-hooks/{token}", method = { RequestMethod.POST, RequestMethod.GET })
	@ResponseStatus(HttpStatus.CREATED)
	TriggerResponse trigger(@PathVariable String token) {
		return service.trigger(token);
	}

}
