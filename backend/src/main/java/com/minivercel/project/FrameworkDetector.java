package com.minivercel.project;

import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Decides how to build a repository from its package.json, the same way real platforms do:
 * look at the declared dependencies, not at file names or guesses.
 */
@Component
public class FrameworkDetector {

	private final JsonMapper mapper;

	public FrameworkDetector(JsonMapper mapper) {
		this.mapper = mapper;
	}

	/** @param packageJson contents of package.json, or null when the repository has none */
	public Framework detect(String packageJson) {
		if (packageJson == null || packageJson.isBlank()) {
			return Framework.STATIC;
		}
		JsonNode root;
		try {
			root = mapper.readTree(packageJson);
		}
		catch (JacksonException ex) {
			return Framework.STATIC;
		}
		if (hasDependency(root, "vite")) {
			return Framework.VITE;
		}
		if (hasDependency(root, "react-scripts")) {
			return Framework.CREATE_REACT_APP;
		}
		return Framework.STATIC;
	}

	private static boolean hasDependency(JsonNode root, String name) {
		return root.path("dependencies").has(name) || root.path("devDependencies").has(name);
	}

	public static String defaultBuildCommand(Framework framework) {
		return framework == Framework.STATIC ? null : "npm run build";
	}

	public static String defaultOutputDirectory(Framework framework) {
		return switch (framework) {
			case VITE -> "dist";
			case CREATE_REACT_APP -> "build";
			case STATIC -> ".";
		};
	}

}
