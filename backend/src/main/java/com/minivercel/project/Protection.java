package com.minivercel.project;

/** Which of a project's hostnames ask visitors for the deployment password. */
public enum Protection {

	NONE,
	/** Every URL except the production domains: deployment URLs and branch aliases. */
	PREVIEW,
	/** Everything, production included. */
	ALL

}
