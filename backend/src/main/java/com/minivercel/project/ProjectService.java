package com.minivercel.project;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.minivercel.common.ApiException;
import com.minivercel.common.PageResponse;
import com.minivercel.config.AppProperties;
import com.minivercel.crypto.SecretCipher;
import com.minivercel.deployment.DeploymentArtifactRepository;
import com.minivercel.deployment.DeploymentDtos.DeploymentResponse;
import com.minivercel.deployment.DeploymentMapper;
import com.minivercel.deployment.DeploymentRepository;
import com.minivercel.deployment.DomainRepository;
import com.minivercel.github.GithubAccountRepository;
import com.minivercel.github.GithubAccountService;
import com.minivercel.github.GithubClient;
import com.minivercel.github.GithubDtos.GhRepo;
import com.minivercel.project.ProjectDtos.CreateProjectRequest;
import com.minivercel.project.ProjectDtos.ProjectResponse;
import com.minivercel.project.ProjectDtos.UpdateProjectRequest;
import com.minivercel.storage.StorageProvider;
import com.minivercel.user.User;
import com.minivercel.user.UserRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ProjectService {

	private static final Logger log = LoggerFactory.getLogger(ProjectService.class);

	private final ProjectRepository projects;

	private final UserRepository users;

	private final DeploymentRepository deployments;

	private final DeploymentArtifactRepository artifacts;

	private final DomainRepository domains;

	private final GithubAccountRepository githubAccounts;

	private final GithubAccountService githubAccountService;

	private final GithubClient github;

	private final FrameworkDetector frameworkDetector;

	private final SecretCipher cipher;

	private final StorageProvider storage;

	private final DeploymentMapper deploymentMapper;

	private final AppProperties properties;

	private final TransactionTemplate transactions;

	private final PasswordEncoder passwordEncoder;

	private final SecureRandom random = new SecureRandom();

	public ProjectService(ProjectRepository projects, UserRepository users, DeploymentRepository deployments,
			DeploymentArtifactRepository artifacts, DomainRepository domains, GithubAccountRepository githubAccounts,
			GithubAccountService githubAccountService, GithubClient github, FrameworkDetector frameworkDetector,
			SecretCipher cipher, StorageProvider storage, DeploymentMapper deploymentMapper, AppProperties properties,
			TransactionTemplate transactions, PasswordEncoder passwordEncoder) {
		this.projects = projects;
		this.users = users;
		this.deployments = deployments;
		this.artifacts = artifacts;
		this.domains = domains;
		this.githubAccounts = githubAccounts;
		this.githubAccountService = githubAccountService;
		this.github = github;
		this.frameworkDetector = frameworkDetector;
		this.cipher = cipher;
		this.storage = storage;
		this.deploymentMapper = deploymentMapper;
		this.properties = properties;
		this.transactions = transactions;
		this.passwordEncoder = passwordEncoder;
	}

	/**
	 * Imports a repository as a project. The GitHub calls happen before the database
	 * transaction, so a slow GitHub never holds a database connection open.
	 */
	public ProjectResponse create(UUID userId, CreateProjectRequest request) {
		String name = request.name().trim();
		String fullName = BuildInputs.requireRepoFullName(request.repoFullName().trim());
		String installCommand = BuildInputs.normalizeCommand(request.installCommand(), "Install command");
		String buildCommand = BuildInputs.normalizeCommand(request.buildCommand(), "Build command");
		String outputDirectory = BuildInputs.normalizeOutputDirectory(request.outputDirectory());
		String rootDirectory = BuildInputs.normalizeRootDirectory(request.rootDirectory());
		String nodeVersion = request.nodeVersion() == null ? "22" : BuildInputs.requireNodeVersion(request.nodeVersion());
		if (projects.existsByOwnerIdAndName(userId, name)) {
			throw ApiException.conflict("You already have a project named '" + name + "'");
		}

		String[] parts = fullName.split("/");
		String token = githubAccountService.tokenFor(userId).orElse(null);
		GhRepo repo = github.getRepository(token, parts[0], parts[1]);
		String branch = (request.productionBranch() == null || request.productionBranch().isBlank())
				? repo.defaultBranch() : request.productionBranch().trim();
		BuildInputs.requireBranch(branch);
		Framework framework = frameworkDetector
			.detect(github.getFile(token, parts[0], parts[1],
					rootDirectory == null ? "package.json" : rootDirectory + "/package.json", branch));

		UUID projectId = transactions.execute(status -> {
			User owner = users.findById(userId)
				.orElseThrow(() -> ApiException.unauthorized("Account no longer exists"));
			Project project = new Project(owner, name, uniqueSlug(name), repo.id(), repo.fullName(), branch,
					framework);
			project.setBuildSettings(installCommand, buildCommand, outputDirectory);
			project.setRootDirectory(rootDirectory);
			project.setNodeVersion(nodeVersion);
			return projects.save(project).getId();
		});
		log.info("User {} imported {} as project {} ({})", userId, repo.fullName(), projectId, framework);

		if (token != null) {
			registerWebhook(projectId, token, parts[0], parts[1]);
		}
		return get(userId, projectId);
	}

	/** Best effort: a project without a webhook still deploys manually. */
	private void registerWebhook(UUID projectId, String token, String owner, String repo) {
		if (!properties.webhooksEnabled()) {
			log.info("PUBLIC_URL is not set; skipping webhook registration for project {}", projectId);
			return;
		}
		try {
			byte[] bytes = new byte[32];
			random.nextBytes(bytes);
			String secret = HexFormat.of().formatHex(bytes);
			String callback = properties.publicUrl().replaceAll("/+$", "") + "/api/webhooks/github";
			long hookId = github.createPushWebhook(token, owner, repo, callback, secret);
			transactions.executeWithoutResult(status -> projects.findById(projectId)
				.ifPresent(project -> project.setWebhook(hookId, cipher.encrypt(secret))));
		}
		catch (ApiException ex) {
			log.warn("Could not register webhook for project {}: {}", projectId, ex.getMessage());
		}
	}

	private String uniqueSlug(String name) {
		String base = SlugGenerator.slugify(name);
		String candidate = base;
		for (int attempt = 0; attempt < 10; attempt++) {
			boolean taken = projects.existsBySlug(candidate)
					|| domains.existsByHostname(properties.hosting().hostnameFor(candidate));
			if (!taken) {
				return candidate;
			}
			candidate = base + "-" + SlugGenerator.randomSuffix(4);
		}
		throw ApiException.conflict("Could not allocate a unique project URL; try another name");
	}

	@Transactional(readOnly = true)
	public PageResponse<ProjectResponse> list(UUID userId, Pageable pageable) {
		return PageResponse.of(projects.findByOwnerId(userId, pageable), this::toResponse);
	}

	@Transactional(readOnly = true)
	public ProjectResponse get(UUID userId, UUID projectId) {
		return toResponse(require(userId, projectId));
	}

	@Transactional
	public ProjectResponse update(UUID userId, UUID projectId, UpdateProjectRequest request) {
		Project project = require(userId, projectId);
		if (request.name() != null && !request.name().trim().equals(project.getName())) {
			String name = request.name().trim();
			if (name.isEmpty()) {
				throw ApiException.badRequest("Name must not be blank");
			}
			if (projects.existsByOwnerIdAndName(userId, name)) {
				throw ApiException.conflict("You already have a project named '" + name + "'");
			}
			project.rename(name);
		}
		if (request.productionBranch() != null) {
			project.setProductionBranch(BuildInputs.requireBranch(request.productionBranch().trim()));
		}
		project.setBuildSettings(
				request.installCommand() == null ? project.getInstallCommand()
						: BuildInputs.normalizeCommand(request.installCommand(), "Install command"),
				request.buildCommand() == null ? project.getBuildCommand()
						: BuildInputs.normalizeCommand(request.buildCommand(), "Build command"),
				request.outputDirectory() == null ? project.getOutputDirectory()
						: BuildInputs.normalizeOutputDirectory(request.outputDirectory()));
		if (request.rootDirectory() != null) {
			project.setRootDirectory(BuildInputs.normalizeRootDirectory(request.rootDirectory()));
		}
		if (request.nodeVersion() != null) {
			project.setNodeVersion(BuildInputs.requireNodeVersion(request.nodeVersion()));
		}
		return toResponse(project);
	}

	/**
	 * Turns Deployment Protection on, off, or changes its scope. A password is required when
	 * turning it on; when it is already on, leaving the password empty keeps the current one.
	 */
	@Transactional
	public ProjectResponse setProtection(UUID userId, UUID projectId, Protection protection, String password) {
		Project project = require(userId, projectId);
		if (protection == null) {
			throw ApiException.badRequest("Choose NONE, PREVIEW or ALL");
		}
		if (protection == Protection.NONE) {
			project.setProtection(Protection.NONE, null);
			return toResponse(project);
		}
		String hash = project.getProtectionPasswordHash();
		if (password != null && !password.isBlank()) {
			if (password.length() < 6) {
				throw ApiException.badRequest("Use a password of at least 6 characters");
			}
			hash = passwordEncoder.encode(password);
		}
		if (hash == null) {
			throw ApiException.badRequest("Set a password to protect deployments");
		}
		project.setProtection(protection, hash);
		log.info("User {} set protection of project {} to {}", userId, projectId, protection);
		return toResponse(project);
	}

	/** Removes the project, its GitHub webhook, and every stored build artifact. */
	public void delete(UUID userId, UUID projectId) {
		record Removal(List<String> storageKeys, Long hookId, String repoFullName) {
		}
		Removal removal = transactions.execute(status -> {
			Project project = require(userId, projectId);
			List<String> keys = artifacts.findStorageKeysByProjectId(projectId);
			Removal result = new Removal(keys, project.getGithubWebhookId(), project.getRepoFullName());
			// Break the project -> deployment pointer first so the cascade can remove deployments.
			project.setProductionDeploymentId(null);
			projects.flush();
			projects.delete(project);
			return result;
		});
		removal.storageKeys().forEach(storage::delete);
		if (removal.hookId() != null) {
			removeWebhook(userId, removal.repoFullName(), removal.hookId());
		}
		log.info("User {} deleted project {} ({} artifacts removed)", userId, projectId,
				removal.storageKeys().size());
	}

	/** Forgets the user's GitHub token and removes the webhooks that depended on it. */
	public void disconnectGithub(UUID userId) {
		String token = githubAccountService.tokenFor(userId).orElse(null);
		if (token == null) {
			return;
		}
		List<Project> owned = projects.findByOwnerId(userId);
		for (Project project : owned) {
			if (project.getGithubWebhookId() != null) {
				removeWebhook(userId, project.getRepoFullName(), project.getGithubWebhookId());
			}
		}
		transactions.executeWithoutResult(status -> {
			projects.findByOwnerId(userId).forEach(project -> project.setWebhook(null, null));
			githubAccounts.findByUserId(userId).ifPresent(githubAccounts::delete);
		});
		log.info("User {} disconnected GitHub", userId);
	}

	private void removeWebhook(UUID userId, String repoFullName, long hookId) {
		try {
			String token = githubAccountService.tokenFor(userId).orElse(null);
			if (token != null) {
				String[] parts = repoFullName.split("/");
				github.deleteWebhook(token, parts[0], parts[1], hookId);
			}
		}
		catch (ApiException ex) {
			log.warn("Could not remove webhook {} from {}: {}", hookId, repoFullName, ex.getMessage());
		}
	}

	public Project require(UUID userId, UUID projectId) {
		return projects.findByIdAndOwnerId(projectId, userId).orElseThrow(() -> ApiException.notFound("Project"));
	}

	private ProjectResponse toResponse(Project project) {
		DeploymentResponse latest = deployments.findFirstByProjectIdOrderByQueuedAtDesc(project.getId())
			.map(deploymentMapper::toResponse)
			.orElse(null);
		String buildCommand = project.getBuildCommand() != null ? project.getBuildCommand()
				: FrameworkDetector.defaultBuildCommand(project.getFramework());
		String outputDirectory = project.getOutputDirectory() != null ? project.getOutputDirectory()
				: FrameworkDetector.defaultOutputDirectory(project.getFramework());
		String productionUrl = project.getProductionDeploymentId() == null ? null
				: properties.hosting().urlFor(project.getSlug());
		return new ProjectResponse(project.getId(), project.getName(), project.getSlug(), project.getRepoFullName(),
				project.getProductionBranch(), project.getFramework(), project.getInstallCommand(),
				project.getBuildCommand(), project.getOutputDirectory(), buildCommand, outputDirectory,
				project.getGithubWebhookId() != null, productionUrl, project.getProductionDeploymentId(), latest,
				project.getRootDirectory(), project.getNodeVersion(), project.getProtection(), project.getCreatedAt(),
				project.getUpdatedAt());
	}

}
