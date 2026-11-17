package com.minivercel.project;

import java.util.List;
import java.util.Map;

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

	/**
	 * Checked in order: meta-frameworks first, because most of them also depend on Vite or
	 * React and would otherwise be detected as those.
	 */
	private static final List<Map.Entry<String, Framework>> SIGNATURES = List.of(
			Map.entry("next", Framework.NEXTJS),
			Map.entry("nuxt", Framework.NUXT),
			Map.entry("@sveltejs/kit", Framework.SVELTEKIT),
			Map.entry("astro", Framework.ASTRO),
			Map.entry("gatsby", Framework.GATSBY),
			Map.entry("@angular/core", Framework.ANGULAR),
			Map.entry("@docusaurus/core", Framework.DOCUSAURUS),
			Map.entry("@11ty/eleventy", Framework.ELEVENTY),
			Map.entry("vite", Framework.VITE),
			Map.entry("react-scripts", Framework.CREATE_REACT_APP),
			Map.entry("@vue/cli-service", Framework.VUE));

	private final JsonMapper mapper;

	public FrameworkDetector(JsonMapper mapper) {
		this.mapper = mapper;
	}

	/** @param packageJson contents of package.json, or null when the repository has none */
	public Framework detect(String packageJson) {
		JsonNode root = parse(packageJson);
		if (root == null) {
			return Framework.STATIC;
		}
		for (Map.Entry<String, Framework> signature : SIGNATURES) {
			if (hasDependency(root, signature.getKey())) {
				return signature.getValue();
			}
		}
		return Framework.STATIC;
	}

	/**
	 * Output directory when the project does not set one. Angular puts the site in
	 * dist/&lt;project&gt;/browser, so it depends on the package name.
	 */
	public String outputDirectory(Framework framework, String packageJson) {
		if (framework == Framework.ANGULAR) {
			JsonNode root = parse(packageJson);
			String name = root == null ? "" : root.path("name").asString("");
			if (name.matches("[A-Za-z0-9._-]{1,100}")) {
				return "dist/" + name + "/browser";
			}
		}
		return framework.outputDirectory();
	}

	private JsonNode parse(String packageJson) {
		if (packageJson == null || packageJson.isBlank()) {
			return null;
		}
		try {
			return mapper.readTree(packageJson);
		}
		catch (JacksonException ex) {
			return null;
		}
	}

	private static boolean hasDependency(JsonNode root, String name) {
		return root.path("dependencies").has(name) || root.path("devDependencies").has(name);
	}

	public static String defaultBuildCommand(Framework framework) {
		return framework.buildCommand();
	}

	public static String defaultOutputDirectory(Framework framework) {
		return framework.outputDirectory();
	}

}
