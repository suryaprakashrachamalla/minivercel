package com.minivercel.worker;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import com.minivercel.deployment.DeploymentDtos.LogLine;
import com.minivercel.deployment.DeploymentEvents;
import com.minivercel.deployment.DeploymentLog;
import com.minivercel.deployment.DeploymentLogRepository;
import com.minivercel.deployment.LogStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Collects one deployment's log lines, masks secrets, and ships them in small batches: first
 * to PostgreSQL (durable), then to Redis pub/sub (live). Batching keeps a chatty build from
 * costing one database round trip per line.
 */
public class DeploymentLogWriter implements AutoCloseable {

	private static final Logger log = LoggerFactory.getLogger(DeploymentLogWriter.class);

	private static final Pattern ANSI = Pattern.compile("\\u001B\\[[0-9;?]*[ -/]*[@-~]");

	private static final int MAX_LINE_LENGTH = 4000;

	private static final int MAX_LINES = 20_000;

	private static final int BATCH_SIZE = 200;

	private static final String MASK = "***";

	private final UUID deploymentId;

	private final List<String> secrets;

	private final DeploymentLogRepository repository;

	private final DeploymentEvents events;

	private final ScheduledFuture<?> ticker;

	private final List<DeploymentLog> buffer = new ArrayList<>();

	private int sequence;

	private int written;

	public DeploymentLogWriter(UUID deploymentId, int lastSequence, List<String> secrets,
			DeploymentLogRepository repository, DeploymentEvents events, ScheduledExecutorService scheduler) {
		this.deploymentId = deploymentId;
		this.sequence = lastSequence;
		// Longest first, so a secret that contains another secret is masked as a whole.
		this.secrets = secrets.stream()
			.filter(secret -> secret != null && secret.length() >= 4)
			.sorted(Comparator.comparingInt(String::length).reversed())
			.toList();
		this.repository = repository;
		this.events = events;
		this.ticker = scheduler.scheduleWithFixedDelay(this::flushQuietly, 300, 300, TimeUnit.MILLISECONDS);
	}

	/** A line produced by the platform itself. */
	public void system(String message) {
		write(LogStream.SYSTEM, message);
	}

	/** A line produced by the repository's own commands. */
	public void output(String message) {
		write(LogStream.STDOUT, message);
	}

	private synchronized void write(LogStream stream, String message) {
		if (written >= MAX_LINES) {
			return;
		}
		String text = (++written == MAX_LINES) ? "Log limit reached; further output is not shown"
				: sanitize(message);
		buffer.add(new DeploymentLog(deploymentId, ++sequence, stream, text));
		if (buffer.size() >= BATCH_SIZE) {
			flush();
		}
	}

	private String sanitize(String message) {
		String text = ANSI.matcher(message).replaceAll("").replace("\u0000", "");
		for (String secret : secrets) {
			text = text.replace(secret, MASK);
		}
		return text.length() > MAX_LINE_LENGTH ? text.substring(0, MAX_LINE_LENGTH) + " [truncated]" : text;
	}

	public synchronized void flush() {
		if (buffer.isEmpty()) {
			return;
		}
		List<DeploymentLog> batch = new ArrayList<>(buffer);
		buffer.clear();
		// Database first: a line a subscriber receives live is then guaranteed to be replayable.
		List<LogLine> lines = repository.saveAll(batch).stream().map(LogLine::of).toList();
		events.publishLogs(deploymentId, lines);
	}

	private void flushQuietly() {
		try {
			flush();
		}
		catch (RuntimeException ex) {
			log.warn("Could not store logs for deployment {}: {}", deploymentId, ex.getMessage());
		}
	}

	@Override
	public void close() {
		ticker.cancel(false);
		flushQuietly();
	}

}
