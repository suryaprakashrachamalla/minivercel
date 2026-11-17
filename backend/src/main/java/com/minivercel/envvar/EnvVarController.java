package com.minivercel.envvar;

import java.util.List;
import java.util.UUID;

import com.minivercel.envvar.EnvVarService.EnvVarResponse;
import com.minivercel.security.CurrentUser;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projects/{projectId}/env")
@Tag(name = "Environment variables")
public class EnvVarController {

	private final EnvVarService service;

	public EnvVarController(EnvVarService service) {
		this.service = service;
	}

	/** value may be omitted to change only the targets of an existing variable. */
	public record PutEnvVarRequest(@NotBlank String key, String value, Boolean production, Boolean preview) {
	}

	@GetMapping
	List<EnvVarResponse> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId) {
		return service.list(CurrentUser.id(jwt), projectId);
	}

	/** Creates the variable or replaces its value. */
	@PutMapping
	EnvVarResponse put(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId,
			@Valid @RequestBody PutEnvVarRequest request) {
		return service.put(CurrentUser.id(jwt), projectId, request.key(), request.value(), request.production(),
				request.preview());
	}

	@DeleteMapping("/{key}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID projectId, @PathVariable String key) {
		service.delete(CurrentUser.id(jwt), projectId, key);
	}

}
