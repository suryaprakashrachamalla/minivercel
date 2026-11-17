package com.minivercel.project;

/**
 * Framework presets. Each one knows how to build a static site: install, build, then publish
 * one output directory. Frameworks that can also render on a server (Next.js, Nuxt,
 * SvelteKit) are supported in their static-export mode.
 */
public enum Framework {

	STATIC("Other", null, "."),
	VITE("Vite", "npm run build", "dist"),
	CREATE_REACT_APP("Create React App", "npm run build", "build"),
	NEXTJS("Next.js", "npm run build", "out"),
	NUXT("Nuxt", "npx nuxt generate", ".output/public"),
	SVELTEKIT("SvelteKit", "npm run build", "build"),
	ASTRO("Astro", "npm run build", "dist"),
	GATSBY("Gatsby", "npm run build", "public"),
	ANGULAR("Angular", "npm run build", "dist"),
	VUE("Vue.js", "npm run build", "dist"),
	DOCUSAURUS("Docusaurus", "npm run build", "build"),
	ELEVENTY("Eleventy", "npx @11ty/eleventy", "_site");

	private final String label;

	private final String buildCommand;

	private final String outputDirectory;

	Framework(String label, String buildCommand, String outputDirectory) {
		this.label = label;
		this.buildCommand = buildCommand;
		this.outputDirectory = outputDirectory;
	}

	public String label() {
		return label;
	}

	/** Null means there is nothing to build: the files are published as they are. */
	public String buildCommand() {
		return buildCommand;
	}

	public String outputDirectory() {
		return outputDirectory;
	}

	/** Extra guidance shown when the build output is missing. */
	public String outputHint() {
		return switch (this) {
			case NEXTJS -> "Next.js must be exported statically: set output: 'export' in next.config.js.";
			case SVELTEKIT -> "SvelteKit needs @sveltejs/adapter-static to produce a static site.";
			case ANGULAR -> "Angular writes to dist/<project>/browser; set that as the Output Directory.";
			default -> null;
		};
	}

}
