package com.minivercel.deployment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Size;

public final class DeploymentDtos {

	private DeploymentDtos() {
	}

	/** Optional body for "Deploy": omit the branch to build the project's production branch. */
	public record DeployRequest(@Size(max = 255) String branch) {
	}

	public record DeploymentResponse(UUID id, UUID projectId, String projectName, DeploymentStatus status,
			DeploymentType type, DeploymentTrigger trigger, String branch, String commitSha, String commitMessage,
			String commitAuthor, String url, boolean production, int attempt, String errorMessage, Instant queuedAt,
			Instant startedAt, Instant finishedAt, Long durationMs) {
	}

	public record LogLine(int seq, LogStream stream, String message, Instant at) {

		public static LogLine of(DeploymentLog log) {
			return new LogLine(log.getSequence(), log.getStream(), log.getMessage(), log.getLoggedAt());
		}
	}

	public record LogPage(List<LogLine> lines, int lastSeq, boolean hasMore) {
	}

	/** What travels over Redis pub/sub from the worker to every API instance streaming logs. */
	public record DeploymentEvent(String type, DeploymentStatus status, List<LogLine> lines) {

		public static DeploymentEvent status(DeploymentStatus status) {
			return new DeploymentEvent("status", status, null);
		}

		public static DeploymentEvent logs(List<LogLine> lines) {
			return new DeploymentEvent("logs", null, lines);
		}
	}

}
