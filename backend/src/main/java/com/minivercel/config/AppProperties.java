package com.minivercel.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/** Typed view of everything under {@code app.*} in application.yml. */
@ConfigurationProperties("app")
public record AppProperties(Jwt jwt, String encryptionKey, String frontendUrl, String publicUrl, Github github,
		Hosting hosting, Storage storage, Build build, Worker worker) {

	public record Jwt(String secret, Duration ttl) {
	}

	public record Github(String clientId, String clientSecret, String apiBaseUrl, String oauthBaseUrl,
			String cloneBaseUrl) {

		public boolean oauthConfigured() {
			return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
		}
	}

	public record Hosting(String scheme, String baseDomain, int port) {

		public String hostnameFor(String label) {
			return label + "." + baseDomain;
		}

		public String urlFor(String label) {
			boolean defaultPort = (port == 80 && "http".equals(scheme)) || (port == 443 && "https".equals(scheme));
			return scheme + "://" + hostnameFor(label) + (defaultPort ? "" : ":" + port);
		}
	}

	public record Storage(String root) {
	}

	public record Build(String gitImage, String nodeImage, String memory, String cpus, int pidsLimit,
			Duration cloneTimeout, Duration installTimeout, Duration buildTimeout, DataSize maxArtifactSize,
			int maxArtifactFiles) {
	}

	public record Worker(boolean enabled, int concurrency, int maxAttempts) {
	}

	public boolean webhooksEnabled() {
		return publicUrl != null && !publicUrl.isBlank();
	}

}
