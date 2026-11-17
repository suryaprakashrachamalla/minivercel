package com.minivercel.project;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Set;

/** Builds DNS-safe hostname labels from free-text names. */
public final class SlugGenerator {

	private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";

	private static final Set<String> RESERVED = Set.of("www", "api", "app", "admin", "dashboard", "internal");

	private static final SecureRandom RANDOM = new SecureRandom();

	private SlugGenerator() {
	}

	public static String slugify(String name) {
		String slug = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
		if (slug.length() > 40) {
			slug = slug.substring(0, 40).replaceAll("-+$", "");
		}
		return (slug.isEmpty() || RESERVED.contains(slug)) ? "project" : slug;
	}

	public static String randomSuffix(int length) {
		StringBuilder builder = new StringBuilder(length);
		for (int i = 0; i < length; i++) {
			builder.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
		}
		return builder.toString();
	}

}
