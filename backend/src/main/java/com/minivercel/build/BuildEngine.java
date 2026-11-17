package com.minivercel.build;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import com.minivercel.build.ArtifactExtractor.ArtifactInfo;
import com.minivercel.build.ContainerRuntime.ContainerSpec;
import com.minivercel.build.ContainerRuntime.ContainerTimeoutException;
import com.minivercel.config.AppProperties;

import org.springframework.stereotype.Component;

/**
 * The individual build steps, each one a short-lived container sharing a per-deployment volume.
 *
 * <pre>
 * clone    git image    network on    has the GitHub token    runs only git, never repo code
 * install  node image   network on    user env vars only      runs repo code (npm scripts)
 * build    node image   network OFF   user env vars only      runs repo code
 * export   git image    network OFF   nothing                 tars the output directory
 * </pre>
 *
 * The GitHub token and untrusted code are never in the same container. Fixed scripts receive
 * their parameters as environment variables, so user input is never spliced into shell text.
 *
 * Build cache: install and build may mount a per-project volume at /cache that keeps npm's
 * download cache between deployments. Production and preview builds use separate caches, so a
 * preview of an untrusted branch can never plant packages that a production build then uses.
 */
@Component
public class BuildEngine {

	/** Unprivileged user that owns the workspace and runs all repository code. */
	private static final String BUILD_USER = "1000:1000";

	private static final String SOURCE_DIR = "/workspace/src";

	private static final String COMMIT_MARKER = "__MV_COMMIT__";

	private static final String NO_ROOT_MARKER = "__MV_NO_ROOT__";

	private static final char FIELD_SEPARATOR = '\u001f';

	private static final String CLONE_SCRIPT = """
			set -eu
			mkdir -p /workspace/src /workspace/.home /workspace/.npm
			cd /workspace/src
			git init -q
			git remote add origin "$MV_REPO_URL"
			if [ -n "${MV_GIT_TOKEN:-}" ]; then
			  git config credential.helper '!f() { echo "username=x-access-token"; echo "password=$MV_GIT_TOKEN"; }; f'
			fi
			git fetch -q --depth 1 origin "$MV_GIT_REF"
			git checkout -q FETCH_HEAD
			echo "__MV_COMMIT__$(git log -1 --format='%H%x1f%an%x1f%s')"
			rm -rf .git
			chown -R 1000:1000 /workspace
			# Hand the (possibly new) cache volume to the build user. Not recursive: its contents
			# were written by builds, and following their links as root would be unsafe.
			if [ -d /cache ]; then chown 1000:1000 /cache; fi
			""";

	private static final String READ_PACKAGE_JSON_SCRIPT = """
			dir="/workspace/src/${MV_ROOT:-.}"
			if [ ! -d "$dir" ]; then echo "__MV_NO_ROOT__"; exit 0; fi
			head -c 1048576 "$dir/package.json" 2>/dev/null || true
			""";

	private static final String DEFAULT_INSTALL_SCRIPT = "if [ -f package-lock.json ]; then npm ci; else npm install; fi";

	private static final String EXPORT_SCRIPT = "cd \"/workspace/src/$MV_OUTPUT_DIR\" && tar -cf - .";

	private final ContainerRuntime runtime;

	private final ArtifactExtractor extractor;

	private final AppProperties properties;

	public BuildEngine(ContainerRuntime runtime, ArtifactExtractor extractor, AppProperties properties) {
		this.runtime = runtime;
		this.extractor = extractor;
		this.properties = properties;
	}

	public record Commit(String sha, String author, String message) {
	}

	/**
	 * Where and how the repository's own commands run.
	 *
	 * @param rootDirectory app directory inside the repository, or null for the root
	 * @param nodeVersion major Node.js version of the build image
	 * @param cacheVolume dependency cache volume, or null to build without cache
	 */
	public record Workspace(String rootDirectory, String nodeVersion, String cacheVolume) {

		String appDir() {
			return rootDirectory == null ? SOURCE_DIR : SOURCE_DIR + "/" + rootDirectory;
		}

		/** Path of a directory of the app, relative to the source root. */
		String relative(String path) {
			return rootDirectory == null ? path : rootDirectory + "/" + path;
		}
	}

	public static String volumeName(UUID deploymentId) {
		return "mv-ws-" + deploymentId;
	}

	public static final String CACHE_PREFIX = "mv-cache-";

	public static String cacheVolumeName(UUID projectId, boolean production) {
		return CACHE_PREFIX + projectId + (production ? "-prod" : "-preview");
	}

	public static String containerName(UUID deploymentId, String step) {
		return "mv-" + deploymentId + "-" + step;
	}

	public void prepare(UUID deploymentId, String cacheVolume, Consumer<String> output)
			throws IOException, InterruptedException {
		runtime.ensureImage(properties.build().gitImage(), output);
		runtime.createVolume(volumeName(deploymentId));
		if (cacheVolume != null) {
			runtime.createVolume(cacheVolume); // no-op when it already exists
		}
	}

	public String nodeImage(String nodeVersion) {
		return properties.build().nodeImage().replace("{version}", nodeVersion == null ? "22" : nodeVersion);
	}

	public void ensureNodeImage(String nodeVersion, Consumer<String> output) throws IOException, InterruptedException {
		runtime.ensureImage(nodeImage(nodeVersion), output);
	}

	public void cleanup(UUID deploymentId) {
		runtime.removeVolume(volumeName(deploymentId));
	}

	/**
	 * Fetches exactly one commit (shallow) into the workspace and reports which commit it was.
	 *
	 * @param ref a branch name or a full commit SHA
	 * @return the commit, or empty when git failed (its output has already been logged)
	 */
	public Optional<Commit> cloneRepository(UUID deploymentId, String repoFullName, String ref, String token,
			String cacheVolume, Consumer<String> output)
			throws IOException, InterruptedException, ContainerTimeoutException {
		Map<String, String> env = new LinkedHashMap<>();
		env.put("MV_REPO_URL", properties.github().cloneBaseUrl() + "/" + repoFullName + ".git");
		env.put("MV_GIT_REF", ref);
		env.put("GIT_TERMINAL_PROMPT", "0");
		env.put("HOME", "/tmp");
		if (token != null) {
			env.put("MV_GIT_TOKEN", token);
		}
		Commit[] commit = new Commit[1];
		// Runs as root only to hand the volumes to the build user; three capabilities, nothing else.
		ContainerSpec spec = new ContainerSpec(containerName(deploymentId, "clone"), properties.build().gitImage(),
				CLONE_SCRIPT, env, volumeName(deploymentId), false, true, null,
				List.of("CHOWN", "DAC_OVERRIDE", "FOWNER"), "/workspace", properties.build().cloneTimeout(),
				cacheVolume);
		int exit = runtime.run(spec, line -> {
			if (line.startsWith(COMMIT_MARKER)) {
				commit[0] = parseCommit(line.substring(COMMIT_MARKER.length()));
			}
			else {
				output.accept(line);
			}
		});
		return (exit == 0 && commit[0] != null) ? Optional.of(commit[0]) : Optional.empty();
	}

	private static Commit parseCommit(String line) {
		String[] parts = line.split(String.valueOf(FIELD_SEPARATOR), 3);
		return parts.length < 3 ? null : new Commit(parts[0], parts[1], parts[2]);
	}

	/**
	 * Contents of the app's package.json, or null if there is none.
	 *
	 * @throws BuildFailedException when the configured root directory does not exist
	 */
	public String readPackageJson(UUID deploymentId, Workspace workspace)
			throws IOException, InterruptedException, ContainerTimeoutException, BuildFailedException {
		StringBuilder content = new StringBuilder();
		boolean[] missingRoot = new boolean[1];
		Map<String, String> env = workspace.rootDirectory() == null ? Map.of()
				: Map.of("MV_ROOT", workspace.rootDirectory());
		ContainerSpec spec = new ContainerSpec(containerName(deploymentId, "inspect"), properties.build().gitImage(),
				READ_PACKAGE_JSON_SCRIPT, env, volumeName(deploymentId), true, false, BUILD_USER, List.of(),
				"/workspace", Duration.ofMinutes(1));
		runtime.run(spec, line -> {
			if (line.equals(NO_ROOT_MARKER)) {
				missingRoot[0] = true;
			}
			else {
				content.append(line).append('\n');
			}
		});
		if (missingRoot[0]) {
			throw new BuildFailedException("Root directory '" + workspace.rootDirectory()
					+ "' does not exist in the repository");
		}
		return content.toString().isBlank() ? null : content.toString();
	}

	/** Dependency install. Needs the network for the package registry. */
	public int install(UUID deploymentId, String command, Map<String, String> userEnv, Workspace workspace,
			Consumer<String> output) throws IOException, InterruptedException, ContainerTimeoutException {
		String script = command != null ? command : DEFAULT_INSTALL_SCRIPT;
		return runtime.run(nodeStep(deploymentId, "install", script, userEnv, true, workspace,
				properties.build().installTimeout()), output);
	}

	/** The build itself runs with no network: it can read the source and nothing else. */
	public int build(UUID deploymentId, String command, Map<String, String> userEnv, Workspace workspace,
			Consumer<String> output) throws IOException, InterruptedException, ContainerTimeoutException {
		return runtime.run(nodeStep(deploymentId, "build", command, userEnv, false, workspace,
				properties.build().buildTimeout()), output);
	}

	private ContainerSpec nodeStep(UUID deploymentId, String step, String script, Map<String, String> userEnv,
			boolean network, Workspace workspace, Duration timeout) {
		Map<String, String> env = new LinkedHashMap<>(userEnv);
		// Set after the user's variables so the sandbox's own values always win.
		env.put("HOME", "/workspace/.home");
		env.put("npm_config_cache", workspace.cacheVolume() != null ? "/cache/npm" : "/workspace/.npm");
		env.put("npm_config_update_notifier", "false");
		env.put("npm_config_fund", "false");
		env.put("CI", "1");
		return new ContainerSpec(containerName(deploymentId, step), nodeImage(workspace.nodeVersion()), script, env,
				volumeName(deploymentId), false, network, BUILD_USER, List.of(), workspace.appDir(), timeout,
				workspace.cacheVolume());
	}

	/** Streams the output directory out of the workspace and into artifact storage. */
	public ArtifactInfo export(UUID deploymentId, String outputDirectory, Workspace workspace, String artifactKey,
			Consumer<String> output) throws IOException, InterruptedException, ContainerTimeoutException,
			BuildFailedException {
		ContainerSpec spec = new ContainerSpec(containerName(deploymentId, "export"), properties.build().gitImage(),
				EXPORT_SCRIPT, Map.of("MV_OUTPUT_DIR", workspace.relative(outputDirectory)), volumeName(deploymentId),
				true, false, BUILD_USER, List.of(), "/workspace", Duration.ofMinutes(5));
		ArtifactInfo[] info = new ArtifactInfo[1];
		BuildFailedException[] rejected = new BuildFailedException[1];
		int exit;
		try {
			exit = runtime.export(spec, stream -> {
				try {
					info[0] = extractor.extract(stream, artifactKey, output);
				}
				catch (BuildFailedException ex) {
					rejected[0] = ex;
					throw new IOException(ex.getMessage(), ex);
				}
			});
		}
		catch (IOException ex) {
			// A rejected artifact surfaces as an IOException from the stream reader; unwrap it.
			if (rejected[0] != null) {
				throw rejected[0] instanceof ArtifactExtractor.OutputMissingException ? missing(outputDirectory)
						: rejected[0];
			}
			throw ex;
		}
		if (exit != 0 || info[0] == null) {
			throw missing(outputDirectory);
		}
		return info[0];
	}

	private static BuildFailedException missing(String outputDirectory) {
		return new BuildFailedException("Output directory '" + outputDirectory + "' was not found after the build");
	}

	public void kill(UUID deploymentId) {
		for (String step : List.of("clone", "inspect", "install", "build", "export")) {
			runtime.kill(containerName(deploymentId, step));
		}
	}

	/** Cache volumes on this Docker host, for cleaning up after deleted projects. */
	public List<String> cacheVolumes() throws IOException, InterruptedException {
		return runtime.listVolumes(CACHE_PREFIX);
	}

	public void removeVolume(String name) {
		runtime.removeVolume(name);
	}

}
