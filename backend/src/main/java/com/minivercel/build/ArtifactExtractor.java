package com.minivercel.build;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Consumer;

import com.minivercel.config.AppProperties;
import com.minivercel.storage.StorageProvider;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.springframework.stereotype.Component;

/**
 * Turns the tar stream coming out of a build container into a stored artifact.
 *
 * The archive was produced by untrusted code, so every entry is checked before anything is
 * written: only regular files, no links or devices, no absolute paths, no "..", no hidden
 * files, and hard limits on total size and file count (a "zip bomb" defence).
 */
@Component
public class ArtifactExtractor {

	private final StorageProvider storage;

	private final long maxBytes;

	private final int maxFiles;

	public ArtifactExtractor(StorageProvider storage, AppProperties properties) {
		this.storage = storage;
		this.maxBytes = properties.build().maxArtifactSize().toBytes();
		this.maxFiles = properties.build().maxArtifactFiles();
	}

	public record ArtifactInfo(long sizeBytes, int fileCount, String checksumSha256) {
	}

	/** Holds the failure so the tar stream can still be drained by the caller's thread. */
	public ArtifactInfo extract(InputStream tarStream, String artifactKey, Consumer<String> warnings)
			throws IOException, BuildFailedException {
		MessageDigest overall = sha256();
		long totalBytes = 0;
		int fileCount = 0;
		boolean hasIndex = false;
		int entries = 0;
		try (TarArchiveInputStream tar = new TarArchiveInputStream(tarStream)) {
			TarArchiveEntry entry;
			while ((entry = tar.getNextEntry()) != null) {
				entries++;
				String path = normalize(entry.getName());
				if (path.isEmpty() || entry.isDirectory()) {
					continue;
				}
				if (!entry.isFile() || entry.isLink() || entry.isSymbolicLink()) {
					warnings.accept("Skipped " + path + ": links and special files are not published");
					continue;
				}
				// Safety first: ".." also starts with a dot, and must fail the build, not be skipped.
				if (!isSafe(path)) {
					throw new BuildFailedException("Build output contains an unsafe file path");
				}
				if (isHidden(path)) {
					continue;
				}
				if (++fileCount > maxFiles) {
					throw new BuildFailedException("Build output has more than " + maxFiles + " files");
				}
				MessageDigest fileDigest = sha256();
				long remaining = maxBytes - totalBytes;
				long written = storage.put(artifactKey, path,
						new DigestInputStream(new LimitedInputStream(tar, remaining), fileDigest));
				totalBytes += written;
				overall.update(path.getBytes(StandardCharsets.UTF_8));
				overall.update((byte) 0);
				overall.update(fileDigest.digest());
				hasIndex |= path.equals("index.html");
			}
		}
		catch (SizeLimitExceededException ex) {
			throw new BuildFailedException("Build output is larger than the " + (maxBytes / (1024 * 1024))
					+ " MB limit");
		}
		if (entries == 0) {
			// Not even the directory itself: the export step could not enter it.
			throw new OutputMissingException();
		}
		if (fileCount == 0) {
			throw new BuildFailedException("Build output directory is empty");
		}
		if (!hasIndex) {
			throw new BuildFailedException("Build output has no index.html at its root");
		}
		return new ArtifactInfo(totalBytes, fileCount, HexFormat.of().formatHex(overall.digest()));
	}

	private static String normalize(String name) {
		String path = name.replace('\\', '/');
		while (path.startsWith("./")) {
			path = path.substring(2);
		}
		if (path.equals(".")) {
			return "";
		}
		return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
	}

	/** Dotfiles (.env, .git, .npmrc ...) are never published; .well-known is the web's exception. */
	private static boolean isHidden(String path) {
		for (String segment : path.split("/")) {
			if (segment.startsWith(".") && !segment.equals(".well-known")) {
				return true;
			}
		}
		return false;
	}

	private static boolean isSafe(String path) {
		if (path.startsWith("/") || path.length() > 1024 || path.chars().anyMatch(Character::isISOControl)
				|| path.indexOf(':') >= 0) {
			return false;
		}
		for (String segment : path.split("/")) {
			if (segment.isEmpty() || segment.equals("..") || segment.equals(".")) {
				return false;
			}
		}
		return true;
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The output directory does not exist (the tar stream was empty). */
	public static final class OutputMissingException extends BuildFailedException {

		OutputMissingException() {
			super("Build output directory was not found");
		}

	}

	private static final class SizeLimitExceededException extends IOException {

		SizeLimitExceededException() {
			super("Artifact size limit exceeded");
		}

	}

	/** Fails once more than the allowed number of bytes has been read. Never closes the tar. */
	private static final class LimitedInputStream extends FilterInputStream {

		private long remaining;

		LimitedInputStream(InputStream in, long remaining) {
			super(in);
			this.remaining = remaining;
		}

		@Override
		public int read() throws IOException {
			int value = super.read();
			if (value >= 0 && --remaining < 0) {
				throw new SizeLimitExceededException();
			}
			return value;
		}

		@Override
		public int read(byte[] buffer, int offset, int length) throws IOException {
			int count = super.read(buffer, offset, length);
			if (count > 0 && (remaining -= count) < 0) {
				throw new SizeLimitExceededException();
			}
			return count;
		}

		@Override
		public void close() {
			// The enclosing tar stream is closed by its owner.
		}

	}

}
