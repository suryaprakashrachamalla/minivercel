package com.minivercel.project;

import java.util.Set;
import java.util.regex.Pattern;

import com.minivercel.common.ApiException;

/**
 * Validation for every user-supplied value that later reaches git or a build container.
 * Rejecting bad input here means the build engine only ever sees values with a known shape.
 */
public final class BuildInputs {

	private static final Pattern REPO = Pattern.compile("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$");

	private static final Pattern BRANCH = Pattern.compile("^[A-Za-z0-9._/-]{1,255}$");

	private static final Pattern OUTPUT_DIR = Pattern.compile("^[A-Za-z0-9._/-]{1,255}$");

	private BuildInputs() {
	}

	public static String requireRepoFullName(String value) {
		if (value == null || !REPO.matcher(value).matches() || value.contains("..")) {
			throw ApiException.badRequest("Repository must look like owner/name");
		}
		return value;
	}

	public static String requireBranch(String value) {
		// A leading '-' would be read by git as a command-line option.
		if (value == null || !BRANCH.matcher(value).matches() || value.startsWith("-") || value.contains("..")) {
			throw ApiException.badRequest("Invalid branch name");
		}
		return value;
	}

	/** Blank means "use the framework default" and is stored as null. */
	public static String normalizeCommand(String value, String field) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String trimmed = value.trim();
		if (trimmed.length() > 500 || trimmed.chars().anyMatch(Character::isISOControl)) {
			throw ApiException.badRequest(field + " must be a single line of at most 500 characters");
		}
		return trimmed;
	}

	private static final Set<String> NODE_VERSIONS = Set.of("18", "20", "22", "24");

	public static String requireNodeVersion(String value) {
		if (value == null || !NODE_VERSIONS.contains(value.trim())) {
			throw ApiException.badRequest("Node.js version must be one of 18, 20, 22 or 24");
		}
		return value.trim();
	}

	/** Same rules as the output directory: a relative path inside the repository. */
	public static String normalizeRootDirectory(String value) {
		String normalized = normalizeOutputDirectory(value);
		if (normalized == null) {
			return null;
		}
		normalized = normalized.replaceAll("/+$", "").replaceAll("^\\./", "");
		return normalized.isEmpty() || normalized.equals(".") ? null : normalized;
	}

	/** A relative directory inside the repository; ".." and absolute paths are refused. */
	public static String normalizeOutputDirectory(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String trimmed = value.trim();
		boolean traversal = false;
		for (String segment : trimmed.split("/")) {
			traversal |= segment.equals("..");
		}
		if (!OUTPUT_DIR.matcher(trimmed).matches() || trimmed.startsWith("/") || trimmed.startsWith("-")
				|| traversal) {
			throw ApiException.badRequest("Output directory must be a relative path inside the repository");
		}
		return trimmed;
	}

}
