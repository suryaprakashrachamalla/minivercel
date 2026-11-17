package com.minivercel.envvar;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.minivercel.common.ApiException;
import com.minivercel.crypto.SecretCipher;
import com.minivercel.deployment.DeploymentType;
import com.minivercel.project.Project;
import com.minivercel.project.ProjectService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EnvVarService {

	private static final Pattern KEY = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,254}$");

	/** Variables the build sandbox sets itself; letting a project override them would break it. */
	private static final Set<String> RESERVED = Set.of("PATH", "HOME", "npm_config_cache");

	private static final int MAX_PER_PROJECT = 100;

	private static final int MAX_VALUE_LENGTH = 8192;

	private final EnvironmentVariableRepository variables;

	private final ProjectService projectService;

	private final SecretCipher cipher;

	public EnvVarService(EnvironmentVariableRepository variables, ProjectService projectService,
			SecretCipher cipher) {
		this.variables = variables;
		this.projectService = projectService;
		this.cipher = cipher;
	}

	/** Response type on purpose has no value field: once saved, a secret is write-only. */
	public record EnvVarResponse(UUID id, String key, Instant createdAt, Instant updatedAt) {

		static EnvVarResponse of(EnvironmentVariable variable) {
			return new EnvVarResponse(variable.getId(), variable.getKey(), variable.getCreatedAt(),
					variable.getUpdatedAt());
		}
	}

	@Transactional(readOnly = true)
	public List<EnvVarResponse> list(UUID userId, UUID projectId) {
		projectService.require(userId, projectId);
		return variables.findByProjectIdOrderByKey(projectId).stream().map(EnvVarResponse::of).toList();
	}

	@Transactional
	public EnvVarResponse put(UUID userId, UUID projectId, String key, String value) {
		return put(userId, projectId, key, value, null, null);
	}

	/**
	 * Creates the variable or updates it. A null value keeps the existing value (to change only
	 * the targets); null targets mean "unchanged", or both environments for a new variable.
	 */
	@Transactional
	public EnvVarResponse put(UUID userId, UUID projectId, String key, String value, Boolean production,
			Boolean preview) {
		Project project = projectService.require(userId, projectId);
		if (key == null || !KEY.matcher(key).matches()) {
			throw ApiException.badRequest("Key must contain only letters, digits and underscores, and not start with a digit");
		}
		if (RESERVED.contains(key)) {
			throw ApiException.badRequest(key + " is reserved by the build environment");
		}
		if (value != null && value.length() > MAX_VALUE_LENGTH) {
			throw ApiException.badRequest("Value is limited to " + MAX_VALUE_LENGTH + " characters");
		}
		if (value != null && value.chars().anyMatch(c -> c == '\n' || c == '\r' || c == 0)) {
			throw ApiException.badRequest("Value must be a single line");
		}
		EnvironmentVariable existing = variables.findByProjectIdAndKey(projectId, key).orElse(null);
		boolean toProduction = production != null ? production : existing == null || existing.isTargetProduction();
		boolean toPreview = preview != null ? preview : existing == null || existing.isTargetPreview();
		if (!toProduction && !toPreview) {
			throw ApiException.badRequest("Choose at least one environment");
		}
		if (existing != null) {
			if (value != null) {
				existing.setValueEncrypted(cipher.encrypt(value));
			}
			existing.setTargets(toProduction, toPreview);
			return EnvVarResponse.of(existing);
		}
		if (value == null) {
			throw ApiException.badRequest("Value is required");
		}
		if (variables.countByProjectId(projectId) >= MAX_PER_PROJECT) {
			throw ApiException.conflict("A project can have at most " + MAX_PER_PROJECT + " environment variables");
		}
		EnvironmentVariable created = new EnvironmentVariable(project, key, cipher.encrypt(value));
		created.setTargets(toProduction, toPreview);
		return EnvVarResponse.of(variables.save(created));
	}

	@Transactional
	public void delete(UUID userId, UUID projectId, String key) {
		projectService.require(userId, projectId);
		EnvironmentVariable variable = variables.findByProjectIdAndKey(projectId, key)
			.orElseThrow(() -> ApiException.notFound("Environment variable"));
		variables.delete(variable);
	}

	/** Decrypted values for a build of this type. Worker use only. */
	@Transactional(readOnly = true)
	public Map<String, String> decryptedFor(UUID projectId, DeploymentType type) {
		Map<String, String> result = new LinkedHashMap<>();
		variables.findByProjectIdOrderByKey(projectId)
			.stream()
			.filter(variable -> type == DeploymentType.PRODUCTION ? variable.isTargetProduction()
					: variable.isTargetPreview())
			.forEach(variable -> result.put(variable.getKey(), cipher.decrypt(variable.getValueEncrypted())));
		return result;
	}

}
