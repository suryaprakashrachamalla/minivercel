package com.minivercel.support;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.minivercel.build.ContainerRuntime;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;

/**
 * Stands in for Docker in tests. Each build step is recognised by its container name suffix
 * and answers according to the scenario the test configured, so the real pipeline, artifact
 * extraction, storage and state machine all run unchanged.
 *
 * Every container spec is recorded, which lets tests assert on the sandbox settings (network,
 * user, environment) the engine asked for.
 */
public class FakeContainerRuntime implements ContainerRuntime {

	public static final String COMMIT_SHA = "0123456789abcdef0123456789abcdef01234567";

	/** Hook that runs inside a step, e.g. to cancel the deployment while it "builds". */
	@FunctionalInterface
	public interface StepHook {

		void run(ContainerSpec spec) throws Exception;

	}

	public int cloneExit;

	public String packageJson;

	/** Simulates a configured root directory that does not exist in the repository. */
	public boolean missingRoot;

	public int installExit;

	public int buildExit;

	public List<String> buildOutput;

	/** Files the export step streams out, as path -> content. */
	public Map<String, String> outputFiles;

	/** Extra raw tar entries (symlinks, traversal attempts). */
	public List<TarArchiveEntry> extraEntries;

	public String failOnStep;

	public String timeoutOnStep;

	public IOException infrastructureFailure;

	public final Map<String, StepHook> hooks = new LinkedHashMap<>();

	public final List<ContainerSpec> runs = Collections.synchronizedList(new ArrayList<>());

	public final List<String> removedVolumes = Collections.synchronizedList(new ArrayList<>());

	public final List<String> killed = Collections.synchronizedList(new ArrayList<>());

	public FakeContainerRuntime() {
		reset();
	}

	/** A plain static site that builds successfully. */
	public final void reset() {
		cloneExit = 0;
		packageJson = null;
		missingRoot = false;
		installExit = 0;
		buildExit = 0;
		buildOutput = List.of("build ok");
		outputFiles = new LinkedHashMap<>(Map.of("index.html", "<html><body>hello</body></html>"));
		extraEntries = new ArrayList<>();
		failOnStep = null;
		timeoutOnStep = null;
		infrastructureFailure = null;
		hooks.clear();
		runs.clear();
		removedVolumes.clear();
		killed.clear();
	}

	public ContainerSpec spec(String step) {
		synchronized (runs) {
			return runs.stream().filter(spec -> step(spec).equals(step)).findFirst().orElse(null);
		}
	}

	public List<String> steps() {
		synchronized (runs) {
			return runs.stream().map(FakeContainerRuntime::step).toList();
		}
	}

	private static String step(ContainerSpec spec) {
		return spec.name().substring(spec.name().lastIndexOf('-') + 1);
	}

	@Override
	public void ensureImage(String image, Consumer<String> output) {
	}

	@Override
	public void createVolume(String name) throws IOException {
		if (infrastructureFailure != null) {
			throw infrastructureFailure;
		}
	}

	@Override
	public void removeVolume(String name) {
		removedVolumes.add(name);
	}

	@Override
	public void kill(String containerName) {
		killed.add(containerName);
	}

	@Override
	public int run(ContainerSpec spec, Consumer<String> output) throws IOException, ContainerTimeoutException {
		runs.add(spec);
		String step = step(spec);
		before(step, spec);
		return switch (step) {
			case "clone" -> {
				output.accept("Cloning " + spec.env().get("MV_REPO_URL"));
				if (cloneExit == 0) {
					output.accept("__MV_COMMIT__" + COMMIT_SHA + '\u001f' + "Ada Lovelace" + '\u001f' + "Initial commit");
				}
				else {
					output.accept("fatal: couldn't find remote ref");
				}
				yield cloneExit;
			}
			case "inspect" -> {
				if (missingRoot && spec.env().containsKey("MV_ROOT")) {
					output.accept("__MV_NO_ROOT__");
				}
				else if (packageJson != null) {
					packageJson.lines().forEach(output);
				}
				yield 0;
			}
			case "install" -> {
				output.accept("added 12 packages");
				yield installExit;
			}
			case "build" -> {
				buildOutput.forEach(output);
				yield buildExit;
			}
			default -> 0;
		};
	}

	@Override
	public int export(ContainerSpec spec, StreamConsumer stdout) throws IOException, ContainerTimeoutException {
		runs.add(spec);
		before("export", spec);
		stdout.accept(new ByteArrayInputStream(tar()));
		return 0;
	}

	private void before(String step, ContainerSpec spec) throws IOException, ContainerTimeoutException {
		StepHook hook = hooks.get(step);
		if (hook != null) {
			try {
				hook.run(spec);
			}
			catch (IOException | ContainerTimeoutException | RuntimeException ex) {
				throw ex;
			}
			catch (Exception ex) {
				throw new IllegalStateException(ex);
			}
		}
		if (step.equals(failOnStep)) {
			throw new IOException("Simulated Docker failure during " + step);
		}
		if (step.equals(timeoutOnStep)) {
			throw new ContainerTimeoutException("Step exceeded its time limit of 10 minutes and was stopped");
		}
	}

	private byte[] tar() throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (TarArchiveOutputStream tar = new TarArchiveOutputStream(bytes)) {
			tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
			for (Map.Entry<String, String> file : outputFiles.entrySet()) {
				byte[] content = file.getValue().getBytes(StandardCharsets.UTF_8);
				TarArchiveEntry entry = new TarArchiveEntry("./" + file.getKey());
				entry.setSize(content.length);
				tar.putArchiveEntry(entry);
				tar.write(content);
				tar.closeArchiveEntry();
			}
			for (TarArchiveEntry entry : extraEntries) {
				tar.putArchiveEntry(entry);
				tar.closeArchiveEntry();
			}
		}
		return bytes.toByteArray();
	}

}
