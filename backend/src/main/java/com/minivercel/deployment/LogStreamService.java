package com.minivercel.deployment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.minivercel.common.ApiException;
import com.minivercel.deployment.DeploymentDtos.DeploymentEvent;
import com.minivercel.deployment.DeploymentDtos.LogLine;

import jakarta.annotation.PreDestroy;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Streams a deployment's logs to the browser with Server-Sent Events.
 *
 * The hard part is not losing or duplicating lines when a client connects mid-build:
 * <ol>
 * <li>Subscribe to the live channel first, buffering whatever arrives.</li>
 * <li>Replay everything already stored in the database.</li>
 * <li>Drain the buffer, skipping lines the replay already sent (by sequence number).</li>
 * </ol>
 * The worker stores lines before publishing them, so every line is in at least one of the two
 * sources. The sequence number is also the SSE event id, which lets a reconnecting browser
 * say "resume after line N" through the Last-Event-ID header.
 */
@Service
public class LogStreamService {

	private static final long TIMEOUT_MS = Duration.ofMinutes(30).toMillis();

	private static final int REPLAY_PAGE = 1000;

	private final DeploymentRepository deployments;

	private final DeploymentLogRepository logs;

	private final DeploymentEvents events;

	private final RedisMessageListenerContainer listenerContainer;

	private final ExecutorService replayExecutor = Executors.newVirtualThreadPerTaskExecutor();

	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
		Thread thread = new Thread(runnable, "sse-closer");
		thread.setDaemon(true);
		return thread;
	});

	public LogStreamService(DeploymentRepository deployments, DeploymentLogRepository logs, DeploymentEvents events,
			RedisMessageListenerContainer listenerContainer) {
		this.deployments = deployments;
		this.logs = logs;
		this.events = events;
		this.listenerContainer = listenerContainer;
	}

	public SseEmitter stream(UUID userId, UUID deploymentId, int lastEventId) {
		deployments.findOwned(deploymentId, userId).orElseThrow(() -> ApiException.notFound("Deployment"));

		SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
		Subscription subscription = new Subscription(emitter, lastEventId);
		ChannelTopic topic = new ChannelTopic(DeploymentEvents.channel(deploymentId));
		MessageListener listener = (message, pattern) -> subscription
			.onLive(events.parse(new String(message.getBody(), StandardCharsets.UTF_8)));
		listenerContainer.addMessageListener(listener, topic);

		Runnable unsubscribe = () -> listenerContainer.removeMessageListener(listener, topic);
		emitter.onCompletion(unsubscribe);
		emitter.onError(error -> unsubscribe.run());
		emitter.onTimeout(emitter::complete);

		replayExecutor.execute(() -> {
			try {
				DeploymentStatus status = deployments.findStatus(deploymentId).orElse(DeploymentStatus.FAILED);
				subscription.sendStatus(status);
				int cursor = lastEventId;
				while (true) {
					List<LogLine> page = logs
						.findByDeploymentIdAndSequenceGreaterThanOrderBySequence(deploymentId, cursor,
								PageRequest.of(0, REPLAY_PAGE))
						.stream()
						.map(LogLine::of)
						.toList();
					subscription.sendLines(page);
					if (page.size() < REPLAY_PAGE) {
						break;
					}
					cursor = page.get(page.size() - 1).seq();
				}
				subscription.replayFinished();
				if (status.isTerminal()) {
					emitter.complete();
				}
			}
			catch (Exception ex) {
				emitter.completeWithError(ex);
			}
		});
		return emitter;
	}

	@PreDestroy
	void shutdown() {
		replayExecutor.shutdownNow();
		scheduler.shutdownNow();
	}

	/** Per-client state. All sends are serialized so replayed and live lines cannot interleave. */
	private final class Subscription {

		private final SseEmitter emitter;

		private final List<DeploymentEvent> buffered = new ArrayList<>();

		private int lastSeq;

		private boolean replaying = true;

		private boolean closed;

		Subscription(SseEmitter emitter, int lastSeq) {
			this.emitter = emitter;
			this.lastSeq = lastSeq;
		}

		synchronized void onLive(DeploymentEvent event) {
			if (replaying) {
				buffered.add(event);
			}
			else {
				handle(event);
			}
		}

		synchronized void replayFinished() {
			replaying = false;
			buffered.forEach(this::handle);
			buffered.clear();
		}

		private void handle(DeploymentEvent event) {
			if (event.lines() != null) {
				sendLines(event.lines());
			}
			if (event.status() != null) {
				sendStatus(event.status());
				if (event.status().isTerminal()) {
					// The worker's last few lines can trail the status change slightly.
					scheduler.schedule(emitter::complete, 1500, TimeUnit.MILLISECONDS);
				}
			}
		}

		synchronized void sendLines(List<LogLine> lines) {
			for (LogLine line : lines) {
				if (line.seq() > lastSeq) {
					send(SseEmitter.event().id(String.valueOf(line.seq())).name("log")
						.data(line, MediaType.APPLICATION_JSON));
					lastSeq = line.seq();
				}
			}
		}

		synchronized void sendStatus(DeploymentStatus status) {
			send(SseEmitter.event().name("status").data(status.name()));
		}

		private void send(SseEmitter.SseEventBuilder event) {
			if (closed) {
				return;
			}
			try {
				emitter.send(event);
			}
			catch (IOException | IllegalStateException ex) {
				// The browser went away. Completing triggers the unsubscribe callback.
				closed = true;
				emitter.completeWithError(ex);
			}
		}

	}

}
