package com.minivercel.build;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import com.minivercel.config.AppProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Runs build steps as locked-down Docker containers through the docker CLI.
 *
 * Every argument is passed as its own array element to the process, never through a shell, so
 * nothing a user supplies can be reinterpreted as extra docker options or host commands.
 *
 * Sandbox applied to every container:
 * <ul>
 * <li>all Linux capabilities dropped (only those a step explicitly needs are added back)</li>
 * <li>{@code no-new-privileges}: setuid binaries cannot raise privileges</li>
 * <li>memory, CPU and process-count limits, plus a wall-clock timeout</li>
 * <li>read-only root filesystem; only the workspace volume and a small /tmp are writable</li>
 * <li>never privileged, never given the Docker socket, no host directories mounted</li>
 * <li>no network at all unless the step needs it (clone, dependency install)</li>
 * </ul>
 */
@Component
public class DockerCliRuntime implements ContainerRuntime {

	private static final Logger log = LoggerFactory.getLogger(DockerCliRuntime.class);

	private static final String DOCKER = "docker";

	private final AppProperties.Build config;

	public DockerCliRuntime(AppProperties properties) {
		this.config = properties.build();
	}

	@Override
	public void ensureImage(String image, Consumer<String> output) throws IOException, InterruptedException {
		if (exec(List.of(DOCKER, "image", "inspect", image), line -> {
		}) == 0) {
			return;
		}
		output.accept("Pulling image " + image);
		if (exec(List.of(DOCKER, "pull", "--quiet", image), output) != 0) {
			throw new IOException("Could not pull image " + image);
		}
	}

	@Override
	public void createVolume(String name) throws IOException, InterruptedException {
		if (exec(List.of(DOCKER, "volume", "create", name), line -> {
		}) != 0) {
			throw new IOException("Could not create volume " + name);
		}
	}

	@Override
	public void removeVolume(String name) {
		try {
			exec(List.of(DOCKER, "volume", "rm", "--force", name), line -> {
			});
		}
		catch (IOException ex) {
			log.warn("Could not remove volume {}: {}", name, ex.getMessage());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public List<String> listVolumes(String prefix) throws IOException, InterruptedException {
		List<String> names = new ArrayList<>();
		exec(List.of(DOCKER, "volume", "ls", "--quiet", "--filter", "name=" + prefix), line -> {
			if (line.startsWith(prefix)) {
				names.add(line.trim());
			}
		});
		return names;
	}

	@Override
	public void kill(String containerName) {
		try {
			exec(List.of(DOCKER, "kill", containerName), line -> {
			});
		}
		catch (IOException ex) {
			log.warn("Could not kill container {}: {}", containerName, ex.getMessage());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public int run(ContainerSpec spec, Consumer<String> output)
			throws IOException, InterruptedException, ContainerTimeoutException {
		return runContainer(spec, true, stream -> pumpLines(stream, output));
	}

	@Override
	public int export(ContainerSpec spec, StreamConsumer stdout)
			throws IOException, InterruptedException, ContainerTimeoutException {
		return runContainer(spec, false, stdout);
	}

	private int runContainer(ContainerSpec spec, boolean mergeStderr, StreamConsumer stdout)
			throws IOException, InterruptedException, ContainerTimeoutException {
		Path envFile = Files.createTempFile("mv-env-", ".list");
		try {
			writeEnvFile(envFile, spec.env());
			ProcessBuilder builder = new ProcessBuilder(command(spec, envFile));
			if (mergeStderr) {
				builder.redirectErrorStream(true);
			}
			else {
				builder.redirectError(ProcessBuilder.Redirect.DISCARD);
			}
			Process process = builder.start();
			// The script travels over stdin ("sh -s"), not as a command-line argument. Argument
			// quoting differs between operating systems; a byte stream is the same everywhere.
			try (OutputStream stdin = process.getOutputStream()) {
				stdin.write((spec.script() + '\n').getBytes(StandardCharsets.UTF_8));
			}

			IOException[] failure = new IOException[1];
			Thread reader = Thread.ofVirtual().start(() -> {
				try (InputStream stream = process.getInputStream()) {
					stdout.accept(stream);
				}
				catch (IOException ex) {
					failure[0] = ex;
					process.destroyForcibly();
				}
			});
			try {
				if (!process.waitFor(spec.timeout().toMillis(), TimeUnit.MILLISECONDS)) {
					kill(spec.name());
					process.destroyForcibly();
					throw new ContainerTimeoutException("Step exceeded its time limit of "
							+ spec.timeout().toMinutes() + " minutes and was stopped");
				}
				reader.join(TimeUnit.SECONDS.toMillis(30));
			}
			catch (InterruptedException ex) {
				kill(spec.name());
				process.destroyForcibly();
				throw ex;
			}
			if (failure[0] != null) {
				kill(spec.name());
				throw failure[0];
			}
			return process.exitValue();
		}
		finally {
			Files.deleteIfExists(envFile);
		}
	}

	private List<String> command(ContainerSpec spec, Path envFile) {
		List<String> cmd = new ArrayList<>(List.of(DOCKER, "run", "--rm", "--interactive", "--name", spec.name()));
		cmd.addAll(List.of("--network", spec.network() ? "bridge" : "none"));
		cmd.addAll(List.of("--cap-drop", "ALL"));
		spec.capabilities().forEach(capability -> cmd.addAll(List.of("--cap-add", capability)));
		cmd.addAll(List.of("--security-opt", "no-new-privileges"));
		cmd.addAll(List.of("--memory", config.memory(), "--memory-swap", config.memory()));
		cmd.addAll(List.of("--cpus", config.cpus()));
		cmd.addAll(List.of("--pids-limit", String.valueOf(config.pidsLimit())));
		cmd.add("--read-only");
		cmd.addAll(List.of("--tmpfs", "/tmp:rw,exec,nosuid,size=256m"));
		if (spec.user() != null) {
			cmd.addAll(List.of("--user", spec.user()));
		}
		cmd.addAll(List.of("--volume", spec.volume() + ":/workspace" + (spec.volumeReadOnly() ? ":ro" : "")));
		if (spec.cacheVolume() != null) {
			cmd.addAll(List.of("--volume", spec.cacheVolume() + ":/cache"));
		}
		cmd.addAll(List.of("--workdir", spec.workdir()));
		cmd.addAll(List.of("--env-file", envFile.toString()));
		cmd.addAll(List.of("--entrypoint", "sh", spec.image(), "-s"));
		return cmd;
	}

	/**
	 * Secrets reach the container through a private temp file rather than {@code -e KEY=value}:
	 * command lines are visible to every process on the host, files with 0600 are not.
	 */
	private static void writeEnvFile(Path file, Map<String, String> env) throws IOException {
		StringBuilder content = new StringBuilder();
		for (Map.Entry<String, String> entry : env.entrySet()) {
			String value = entry.getValue();
			if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
				throw new IOException("Environment value for " + entry.getKey() + " contains a line break");
			}
			content.append(entry.getKey()).append('=').append(value).append('\n');
		}
		Files.writeString(file, content, StandardCharsets.UTF_8);
	}

	private static void pumpLines(InputStream stream, Consumer<String> output) throws IOException {
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				output.accept(line);
			}
		}
	}

	private int exec(List<String> command, Consumer<String> output) throws IOException, InterruptedException {
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.redirectErrorStream(true);
		builder.redirectInput(ProcessBuilder.Redirect.from(nullDevice()));
		Process process = builder.start();
		pumpLines(process.getInputStream(), output);
		if (!process.waitFor(10, TimeUnit.MINUTES)) {
			process.destroyForcibly();
			throw new IOException("Timed out: " + String.join(" ", command.subList(0, Math.min(3, command.size()))));
		}
		return process.exitValue();
	}

	private static java.io.File nullDevice() {
		boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
		return new java.io.File(windows ? "NUL" : "/dev/null");
	}

}
