package com.minivercel.deployment;

import java.util.List;
import java.util.UUID;

import com.minivercel.deployment.DeploymentDtos.DeploymentEvent;
import com.minivercel.deployment.DeploymentDtos.LogLine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/**
 * Redis pub/sub bridge between the worker (which produces logs and status changes) and the API
 * (which streams them to browsers). They may be different processes, so they cannot share memory.
 * Pub/sub is fire-and-forget; anything that must survive is also written to PostgreSQL.
 */
@Component
public class DeploymentEvents {

	public static final String CANCEL_CHANNEL = "mv:deploy:cancel";

	private static final Logger log = LoggerFactory.getLogger(DeploymentEvents.class);

	private final StringRedisTemplate redis;

	private final JsonMapper mapper;

	public DeploymentEvents(StringRedisTemplate redis, JsonMapper mapper) {
		this.redis = redis;
		this.mapper = mapper;
	}

	public static String channel(UUID deploymentId) {
		return "mv:deploy:events:" + deploymentId;
	}

	public void publishStatus(UUID deploymentId, DeploymentStatus status) {
		publish(channel(deploymentId), mapper.writeValueAsString(DeploymentEvent.status(status)));
	}

	public void publishLogs(UUID deploymentId, List<LogLine> lines) {
		publish(channel(deploymentId), mapper.writeValueAsString(DeploymentEvent.logs(lines)));
	}

	/** Tells whichever worker is building this deployment to stop its container now. */
	public void publishCancel(UUID deploymentId) {
		publish(CANCEL_CHANNEL, deploymentId.toString());
	}

	public DeploymentEvent parse(String json) {
		return mapper.readValue(json, DeploymentEvent.class);
	}

	private void publish(String channel, String payload) {
		try {
			redis.convertAndSend(channel, payload);
		}
		catch (RuntimeException ex) {
			log.warn("Could not publish to {}: {}", channel, ex.getMessage());
		}
	}

}
