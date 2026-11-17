package com.minivercel.deployment;

public enum DeploymentStatus {

	QUEUED, CLONING, INSTALLING, BUILDING, UPLOADING, READY, FAILED, CANCELLED;

	/** States in which a worker owns the deployment. */
	public static final java.util.Set<DeploymentStatus> RUNNING = java.util.Set.of(CLONING, INSTALLING, BUILDING,
			UPLOADING);

	/** Everything that can still change: waiting in the queue or running. */
	public static final java.util.Set<DeploymentStatus> ACTIVE = java.util.Set.of(QUEUED, CLONING, INSTALLING,
			BUILDING, UPLOADING);

	/** Terminal states never change again. */
	public boolean isTerminal() {
		return this == READY || this == FAILED || this == CANCELLED;
	}

}
