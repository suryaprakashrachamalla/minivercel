package com.minivercel.build;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 */
@Component
public class BuildEngine {

	/** Unprivileged user that owns the workspace and runs all repository code. */
	private static final String BUILD_USER = "1000:1000";

	private static final String SOURCE_DIR = "/workspace/src";

	private static final String COMMIT_MARKER = "__MV_COMMIT__";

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
			""";

	private static final String READ_PACKAGE_JSON_SCRIPT = "head -c 1048576 /workspace/src/package.json 2>/dev/null || true";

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

	public static String volumeName(UUID deploymentId) {
		return "mv-ws-" + deploymentId;
	}

	public static String containerName(UUID deploymentId, String step) {
		return "mv-" + deploymentId + "-" + step;
	}

	public void prepare(UUID deploymentId, Consumer<String> output) throws IOException, InterruptedException {
		runtime.ensureImage(properties.build().gitImage(), output);
		runtime.createVolume(volumeName(deploymentId));
	}

	public void ensureNodeImage(Consumer<String> output) throws IOException, InterruptedException {
		runtime.ensureImage(properties.build().nodeImage(), output);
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
	public java.util.Optional<Commit> cloneRepository(UUID deploymentId, String repoFullName, String ref,
			String token, Consumer<String> output)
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
		// Runs as root only to hand the volume to the build user; three capabilities, nothing else.
		ContainerSpec spec = new ContainerSpec(containerName(deploymentId, "clone"), properties.build().gitImage(),
				CLONE_SCRIPT, env, volumeName(deploymentId), false, true, null,
				List.of("CHOWN", "DAC_OVERRIDE", "FOWNER"), "/workspace", properties.build().cloneTimeout());
		int exit = runtime.run(spec, line -> {
			if (line.startsWith(COMMIT_MARKER)) {
				commit[0] = parseCommit(line.substring(COMMIT_MARKER.length()));
			}
			else {
				output.accept(line);
			}
		});
		return (exit == 0 && commit[0] != null) ? java.util.Optional.of(commit[0]) : java.util.Optional.empty();
	}

	private static Commit parseCommit(String line) {
		String[] parts = line.split(String.valueOf(FIELD_SEPARATOR), 3);
		return parts.length < 3 ? null : new Commit(parts[0], parts[1], parts[2]);
	}

	/** Contents of package.json in the cloned repository, or null if there is none. */
	public String readPackageJson(UUID deploymentId) throws IOException, InterruptedException,
			ContainerTimeoutException {
		StringBuilder content = new StringBuilder();
		ContainerSpec spec = new ContainerSpec(containerName(deploymentId, "inspect"), properties.build().gitImage(),
				READ_PACKAGE_JSON_SCRIPT, Map.of(), volumeName(deploymentId), true, false, BUILD_USER, List.of(),
				"/workspace", Duration.ofMinutes(1));
		runtime.run(spec, line -> content.append(line).append('\n'));
		return content.toString().isBlank() ? null : content.toString();
	}

	/** Dependency install. Needs the network for the package registry. */
	public int install(UUID deploymentId, String command, Map<String, String> userEnv, Consumer<String> output)
			throws IOException, InterruptedException, ContainerTimeoutException {
		String script = command != null ? command : DEFAULT_INSTALL_SCRIPT;
		return runtime.run(nodeStep(deploymentId, "install", script, userEnv, true,
				properties.build().installTimeout()), output);
	}

	/** The build itself runs with no network: it can read the source and nothing else. */
	public int build(UUID deploymentId, String command, Map<String, String> userEnv, Consumer<String> output)
			throws IOException, InterruptedException, ContainerTimeoutException {
		return runtime.run(nodeStep(deploymentId, "build", command, userEnv, false,
				properties.build().buildTimeout()), output);
	}

	private ContainerSpec nodeStep(UUID deploymentId, String step, String script, Map<String, String> userEnv,
			boolean network, Duration timeout) {
		Map<String, String> env = new LinkedHashMap<>(userEnv);
		// Set after the user's variables so the sandbox's own values always win.
		env.put("HOME", "/workspace/.home");
		env.put("npm_config_cache", "/workspace/.npm");
		env.put("npm_config_update_notifier", "false");
		env.put("npm_config_fund", "false");
		return new ContainerSpec(containerName(deploymentId, step), properties.build().nodeImage(), script, env,
				volumeName(deploymentId), false, network, BUILD_USER, List.of(), SOURCE_DIR, timeout);
	}

	/** Streams the output directory out of the workspace and into artifact storage. */
	public ArtifactInfo export(UUID deploymentId, String outputDirectory, String artifactKey,
			Consumer<String> output) throws IOException, InterruptedException, ContainerTimeoutException,
			BuildFailedException {
		ContainerSpec spec = new ContainerSpec(containerName(deploymentId, "export"), properties.build().gitImage(),
				EXPORT_SCRIPT, Map.of("MV_OUTPUT_DIR", outputDirectory), volumeName(deploymentId), true, false,
				BUILD_USER, List.of(), "/workspace", Duration.ofMinutes(5));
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
				throw rejected[0];
			}
			throw ex;
		}
		if (exit != 0 || info[0] == null) {
			throw new BuildFailedException("Output directory '" + outputDirectory + "' was not found after the build");
		}
		return info[0];
	}

	public void kill(UUID deploymentId) {
		for (String step : List.of("clone", "inspect", "install", "build", "export")) {
			runtime.kill(containerName(deploymentId, step));
		}
	}

}
