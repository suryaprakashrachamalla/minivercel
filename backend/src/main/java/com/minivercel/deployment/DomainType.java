package com.minivercel.deployment;

public enum DomainType {

	/** The immutable URL of one deployment. */
	DEPLOYMENT,
	/** The project's own production hostname; follows promotions and rollbacks. */
	PRODUCTION,
	/** project-git-branch: the newest ready deployment of one branch. */
	BRANCH,
	/** A domain the user owns; follows production once verified. */
	CUSTOM

}
