package com.minivercel.build;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The few container operations the build engine needs. Keeping it this small makes the
 * runtime replaceable (Docker CLI today; a remote builder or Kubernetes job later) and lets
 * tests run the whole pipeline against a fake.
 */
public interface ContainerRuntime {

	void ensureImage(String image, Consumer<String> output) throws IOException, InterruptedException;

	void createVolume(String name) throws IOException, InterruptedException;

	void removeVolume(String name);

	/** Runs a container to completion, feeding each output line to the consumer. Returns the exit code. */
	int run(ContainerSpec spec, Consumer<String> output)
			throws IOException, InterruptedException, ContainerTimeoutException;

	/** Runs a container whose standard output is binary data (a tar stream). Returns the exit code. */
	int export(ContainerSpec spec, StreamConsumer stdout)
			throws IOException, InterruptedException, ContainerTimeoutException;

	/** Stops a running container immediately. Unknown names are ignored. */
	void kill(String containerName);

	/** Names of existing volumes starting with this prefix. */
	default List<String> listVolumes(String prefix) throws IOException, InterruptedException {
		return List.of();
	}

	@FunctionalInterface
	interface StreamConsumer {

		void accept(InputStream stream) throws IOException;

	}

	/**
	 * @param script shell script, fed to {@code sh} on standard input
	 * @param env passed through an env file, never on a command line
	 * @param network false gives the container no network interface at all
	 * @param capabilities Linux capabilities to keep; everything else is dropped
	 * @param cacheVolume optional second volume mounted at /cache (dependency cache), or null
	 */
	record ContainerSpec(String name, String image, String script, Map<String, String> env, String volume,
			boolean volumeReadOnly, boolean network, String user, List<String> capabilities, String workdir,
			Duration timeout, String cacheVolume) {

		public ContainerSpec(String name, String image, String script, Map<String, String> env, String volume,
				boolean volumeReadOnly, boolean network, String user, List<String> capabilities, String workdir,
				Duration timeout) {
			this(name, image, script, env, volume, volumeReadOnly, network, user, capabilities, workdir, timeout, null);
		}
	}

	class ContainerTimeoutException extends Exception {

		public ContainerTimeoutException(String message) {
			super(message);
		}

	}

}
