package com.minivercel.queue;

import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Producer side of the job queue: a Redis Stream.
 *
 * The queue only carries a deployment id. PostgreSQL remains the source of truth: if Redis is
 * down or loses the message, the deployment row is still QUEUED and the sweeper re-enqueues
 * it. Delivering the same id twice is harmless because a worker must first win the
 * QUEUED -> CLONING update in the database.
 */
@Component
public class DeploymentQueue {

	public static final String STREAM = "mv:deployments";

	public static final String GROUP = "builders";

	public static final String FIELD = "deploymentId";

	private static final Logger log = LoggerFactory.getLogger(DeploymentQueue.class);

	private final StringRedisTemplate redis;

	public DeploymentQueue(StringRedisTemplate redis) {
		this.redis = redis;
	}

	/** Never throws: a failed enqueue is recovered by the sweeper. */
	public void enqueue(UUID deploymentId) {
		try {
			redis.opsForStream()
				.add(StreamRecords.newRecord().in(STREAM).ofMap(Map.of(FIELD, deploymentId.toString())));
			redis.opsForStream().trim(STREAM, 10_000, true);
		}
		catch (RuntimeException ex) {
			log.warn("Could not enqueue deployment {}; the sweeper will retry: {}", deploymentId, ex.getMessage());
		}
	}

}
