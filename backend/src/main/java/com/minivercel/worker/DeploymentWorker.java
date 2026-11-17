package com.minivercel.worker;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.minivercel.build.BuildEngine;
import com.minivercel.config.AppProperties;
import com.minivercel.deployment.Deployment;
import com.minivercel.deployment.DeploymentEvents;
import com.minivercel.deployment.DeploymentRepository;
import com.minivercel.deployment.DeploymentStatus;
import com.minivercel.project.ProjectRepository;
import com.minivercel.queue.DeploymentQueue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Consumer side of the job queue. Only exists when {@code app.worker.enabled} is true, so the
 * same codebase can run as a pure API process with no access to Docker.
 *
 * All workers share one Redis consumer group, so each queued id is handed to exactly one of
 * them. Reliability does not depend on Redis: the sweeper below reconciles against PostgreSQL.
 */
@Component
@ConditionalOnProperty(name = "app.worker.enabled", havingValue = "true")
public class DeploymentWorker implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(DeploymentWorker.class);

	/** No heartbeat for this long means the worker that owned the build is gone. */
	private static final Duration STALE_AFTER = Duration.ofMinutes(2);

	/** A deployment still QUEUED after this long probably lost its queue message. */
	private static final Duration REQUEUE_AFTER = Duration.ofSeconds(45);

	private final StringRedisTemplate redis;

	private final DeploymentPipeline pipeline;

	private final DeploymentStateService state;

	private final DeploymentRepository deployments;

	private final DeploymentQueue queue;

	private final BuildEngine engine;

	private final RedisMessageListenerContainer listenerContainer;

	private final AppProperties properties;

	private final ProjectRepository projects;

	private final List<Thread> threads = new ArrayList<>();

	private final String consumerPrefix = "worker-" + UUID.randomUUID().toString().substring(0, 8);

	private volatile boolean running;

	public DeploymentWorker(StringRedisTemplate redis, DeploymentPipeline pipeline, DeploymentStateService state,
			DeploymentRepository deployments, DeploymentQueue queue, BuildEngine engine,
			RedisMessageListenerContainer listenerContainer, AppProperties properties, ProjectRepository projects) {
		this.redis = redis;
		this.pipeline = pipeline;
		this.state = state;
		this.deployments = deployments;
		this.queue = queue;
		this.engine = engine;
		this.listenerContainer = listenerContainer;
		this.properties = properties;
		this.projects = projects;
	}

	@Override
	public void start() {
		running = true;
		// Cancel signals: stop the build's containers at once instead of at the next step boundary.
		listenerContainer.addMessageListener((message, pattern) -> {
			try {
				engine.kill(UUID.fromString(new String(message.getBody(), StandardCharsets.UTF_8)));
			}
			catch (IllegalArgumentException ignored) {
				// Not a deployment id; nothing to do.
			}
		}, new ChannelTopic(DeploymentEvents.CANCEL_CHANNEL));

		int concurrency = Math.max(properties.worker().concurrency(), 1);
		for (int i = 0; i < concurrency; i++) {
			String consumer = consumerPrefix + "-" + i;
			Thread thread = new Thread(() -> consume(consumer), "deploy-" + consumer);
			thread.start();
			threads.add(thread);
		}
		log.info("Deployment worker started with {} build slot(s)", concurrency);
	}

	private void consume(String consumerName) {
		ensureGroup();
		while (running) {
			try {
				List<MapRecord<String, Object, Object>> records = redis.opsForStream()
					.read(Consumer.from(DeploymentQueue.GROUP, consumerName), StreamReadOptions.empty().count(1),
							StreamOffset.create(DeploymentQueue.STREAM, ReadOffset.lastConsumed()));
				if (records == null || records.isEmpty()) {
					Thread.sleep(500);
					continue;
				}
				for (MapRecord<String, Object, Object> record : records) {
					// Acknowledge immediately: from here on the database row, not the Redis
					// message, is what guarantees the job is finished or retried.
					redis.opsForStream().acknowledge(DeploymentQueue.STREAM, DeploymentQueue.GROUP, record.getId());
					redis.opsForStream().delete(DeploymentQueue.STREAM, record.getId());
					Object id = record.getValue().get(DeploymentQueue.FIELD);
					if (id != null) {
						pipeline.run(UUID.fromString(id.toString()));
					}
				}
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				return;
			}
			catch (RuntimeException ex) {
				if (!running) {
					return;
				}
				log.warn("Queue consumer {} error: {}", consumerName, ex.getMessage());
				ensureGroup();
				pause();
			}
		}
	}

	private void ensureGroup() {
		try {
			redis.opsForStream().createGroup(DeploymentQueue.STREAM, ReadOffset.from("0"), DeploymentQueue.GROUP);
		}
		catch (RuntimeException ex) {
			// BUSYGROUP: the group already exists, which is the normal case after the first start.
			String message = String.valueOf(ex.getMessage()) + (ex.getCause() != null ? ex.getCause().getMessage() : "");
			if (!message.contains("BUSYGROUP")) {
				log.warn("Could not create consumer group: {}", message);
			}
		}
	}

	private static void pause() {
		try {
			Thread.sleep(2000);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Reconciles the queue with the database, which is the source of truth.
	 * <ul>
	 * <li>Running but no heartbeat: its worker died. Retry it, or fail it after too many attempts.</li>
	 * <li>QUEUED for a while: its message may be lost. Enqueue the id again; duplicates are harmless.</li>
	 * </ul>
	 */
	@Scheduled(fixedDelay = 30_000, initialDelay = 15_000)
	void sweep() {
		if (!running) {
			return;
		}
		try {
			Instant now = Instant.now();
			for (Deployment stale : deployments.findStale(DeploymentStatus.RUNNING, now.minus(STALE_AFTER))) {
				UUID id = stale.getId();
				if (stale.getAttempt() < properties.worker().maxAttempts()) {
					if (state.requeue(id)) {
						log.warn("Deployment {} lost its worker; requeued", id);
						state.announce(id, DeploymentStatus.QUEUED);
						queue.enqueue(id);
					}
				}
				else if (state.fail(id, "The build worker stopped responding")) {
					log.warn("Deployment {} lost its worker too many times; failed", id);
					state.announce(id, DeploymentStatus.FAILED);
				}
			}
			deployments.findQueuedBefore(DeploymentStatus.QUEUED, now.minus(REQUEUE_AFTER)).forEach(queue::enqueue);
		}
		catch (RuntimeException ex) {
			log.warn("Sweep failed: {}", ex.getMessage());
		}
	}

	/**
	 * Build caches outlive deployments by design, but not their project. Deleting a project
	 * happens in the API, which cannot reach Docker, so the worker removes orphaned caches.
	 */
	@Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
	void pruneCaches() {
		if (!running) {
			return;
		}
		try {
			for (String volume : engine.cacheVolumes()) {
				String id = volume.substring(BuildEngine.CACHE_PREFIX.length()).replaceAll("-(prod|preview)$", "");
				try {
					if (!projects.existsById(UUID.fromString(id))) {
						engine.removeVolume(volume);
						log.info("Removed build cache {} of a deleted project", volume);
					}
				}
				catch (IllegalArgumentException ignored) {
					// Not one of ours.
				}
			}
		}
		catch (Exception ex) {
			if (ex instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			log.warn("Cache cleanup failed: {}", ex.getMessage());
		}
	}

	@Override
	public void stop() {
		running = false;
		threads.forEach(Thread::interrupt);
		for (Thread thread : threads) {
			try {
				thread.join(10_000);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}
		threads.clear();
	}

	@Override
	public boolean isRunning() {
		return running;
	}

}
