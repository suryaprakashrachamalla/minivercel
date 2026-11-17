package com.minivercel.deployment;

import java.util.UUID;

import com.minivercel.project.Protection;

/** Everything the edge needs to answer one request for a hostname. */
public record HostRoute(String artifactKey, UUID projectId, DomainType type, Protection protection,
		String passwordHash) {

	/** Whether visitors of this hostname must enter the project's deployment password. */
	public boolean requiresPassword() {
		return switch (protection) {
			case NONE -> false;
			case ALL -> true;
			case PREVIEW -> type == DomainType.DEPLOYMENT || type == DomainType.BRANCH;
		};
	}

}
