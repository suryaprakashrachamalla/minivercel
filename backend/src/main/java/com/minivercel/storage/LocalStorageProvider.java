package com.minivercel.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.minivercel.config.AppProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stores artifacts as plain directories under one root, which Nginx serves directly.
 *
 * Two independent path-traversal defences: artifact keys must match a strict pattern, and
 * every resolved path is checked to still be inside the artifact's own directory.
 */
@Component
public class LocalStorageProvider implements StorageProvider {

	private static final Logger log = LoggerFactory.getLogger(LocalStorageProvider.class);

	private static final Pattern KEY = Pattern.compile("^[a-z0-9][a-z0-9-]{7,63}$");

	private final Path root;

	public LocalStorageProvider(AppProperties properties) throws IOException {
		this.root = Path.of(properties.storage().root()).toAbsolutePath().normalize();
		Files.createDirectories(root);
		log.info("Artifact storage root: {}", root);
	}

	@Override
	public long put(String artifactKey, String relativePath, InputStream content) throws IOException {
		Path base = artifactDir(artifactKey);
		Path target = base.resolve(relativePath).normalize();
		if (!target.startsWith(base) || target.equals(base)) {
			throw new IOException("Path escapes the artifact directory: " + relativePath);
		}
		Files.createDirectories(target.getParent());
		return Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
	}

	@Override
	public boolean exists(String artifactKey) {
		return Files.isDirectory(artifactDir(artifactKey));
	}

	@Override
	public void delete(String artifactKey) {
		Path base = artifactDir(artifactKey);
		if (!Files.exists(base)) {
			return;
		}
		try (Stream<Path> paths = Files.walk(base)) {
			paths.sorted(Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				}
				catch (IOException ex) {
					throw new UncheckedIOException(ex);
				}
			});
		}
		catch (IOException | UncheckedIOException ex) {
			log.warn("Could not fully delete artifact {}: {}", artifactKey, ex.getMessage());
		}
	}

	private Path artifactDir(String artifactKey) {
		if (artifactKey == null || !KEY.matcher(artifactKey).matches()) {
			throw new IllegalArgumentException("Invalid artifact key");
		}
		return root.resolve(artifactKey);
	}

}
