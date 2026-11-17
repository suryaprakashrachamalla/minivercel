package com.minivercel.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import com.minivercel.deployment.DeploymentEvents;
import com.minivercel.deployment.DeploymentLog;
import com.minivercel.deployment.DeploymentLogRepository;
import com.minivercel.deployment.LogStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** Log masking, sanitising, ordering and batching, with the repository and Redis mocked. */
class DeploymentLogWriterTest {

	private final UUID deploymentId = UUID.randomUUID();

	private final List<DeploymentLog> saved = new ArrayList<>();

	private DeploymentLogRepository repository;

	private DeploymentEvents events;

	private ScheduledExecutorService scheduler;

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() {
		repository = mock(DeploymentLogRepository.class);
		events = mock(DeploymentEvents.class);
		scheduler = Executors.newSingleThreadScheduledExecutor();
		when(repository.saveAll(anyList())).thenAnswer(call -> {
			List<DeploymentLog> batch = call.getArgument(0);
			saved.addAll(batch);
			return batch;
		});
	}

	@AfterEach
	void tearDown() {
		scheduler.shutdownNow();
	}

	private List<String> messages() {
		return saved.stream().map(DeploymentLog::getMessage).toList();
	}

	@Test
	void secretsAreMaskedLongestFirst() {
		try (DeploymentLogWriter writer = new DeploymentLogWriter(deploymentId, 0,
				List.of("abcd", "abcd-efgh-1234", "x"), repository, events, scheduler)) {
			writer.output("token=abcd-efgh-1234 short=abcd tiny=x");
		}

		// Values shorter than 4 characters are not masked: "x" would destroy every log line.
		assertThat(messages()).containsExactly("token=*** short=*** tiny=x");
	}

	@Test
	void ansiColourCodesAndNulBytesAreStripped() {
		try (DeploymentLogWriter writer = new DeploymentLogWriter(deploymentId, 0, List.of(), repository, events,
				scheduler)) {
			writer.output("\u001B[32m✓ built\u001B[0m in 1.2s\u0000");
		}

		assertThat(messages()).containsExactly("✓ built in 1.2s");
	}

	@Test
	void sequenceNumbersContinueFromThePreviousAttempt() {
		try (DeploymentLogWriter writer = new DeploymentLogWriter(deploymentId, 41, List.of(), repository, events,
				scheduler)) {
			writer.system("one");
			writer.output("two");
		}

		assertThat(saved).extracting(DeploymentLog::getSequence).containsExactly(42, 43);
		assertThat(saved).extracting(DeploymentLog::getStream).containsExactly(LogStream.SYSTEM, LogStream.STDOUT);
	}

	@Test
	void linesAreStoredBeforeTheyArePublishedLive() {
		try (DeploymentLogWriter writer = new DeploymentLogWriter(deploymentId, 0, List.of(), repository, events,
				scheduler)) {
			writer.system("hello");
			writer.flush();
		}

		InOrder order = inOrder(repository, events);
		order.verify(repository).saveAll(anyList());
		order.verify(events).publishLogs(eq(deploymentId), anyList());
	}

	@Test
	void veryLongLinesAreTruncated() {
		try (DeploymentLogWriter writer = new DeploymentLogWriter(deploymentId, 0, List.of(), repository, events,
				scheduler)) {
			writer.output("y".repeat(10_000));
		}

		assertThat(messages().get(0)).hasSize(4000 + " [truncated]".length()).endsWith("[truncated]");
	}

}
