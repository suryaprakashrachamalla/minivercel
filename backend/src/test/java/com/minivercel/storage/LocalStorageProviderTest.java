package com.minivercel.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.minivercel.config.AppProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalStorageProviderTest {

	@TempDir
	Path root;

	private LocalStorageProvider storage;

	@BeforeEach
	void setUp() throws IOException {
		storage = new LocalStorageProvider(new AppProperties(null, null, null, null, null, null,
				new AppProperties.Storage(root.toString()), null, null));
	}

	private static ByteArrayInputStream text(String value) {
		return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void storesFilesUnderTheArtifactKey() throws IOException {
		long written = storage.put("artifact-0001", "assets/app.js", text("console.log(1)"));

		assertThat(written).isEqualTo(14);
		assertThat(root.resolve("artifact-0001/assets/app.js")).hasContent("console.log(1)");
		assertThat(storage.exists("artifact-0001")).isTrue();
	}

	@Test
	void pathsCannotEscapeTheArtifactDirectory() {
		assertThatThrownBy(() -> storage.put("artifact-0002", "../artifact-0003/index.html", text("x")))
			.isInstanceOf(IOException.class);
		assertThatThrownBy(() -> storage.put("artifact-0002", "../../outside.txt", text("x")))
			.isInstanceOf(IOException.class);
		assertThat(Files.exists(root.resolve("artifact-0003"))).isFalse();
		assertThat(Files.exists(root.getParent().resolve("outside.txt"))).isFalse();
	}

	@Test
	void artifactKeysAreStrictlyValidated() {
		for (String key : new String[] { "../etc", "short", "UPPER-CASE-KEY", "key/with/slash", "" }) {
			assertThatThrownBy(() -> storage.put(key, "index.html", text("x")))
				.isInstanceOf(IllegalArgumentException.class);
		}
	}

	@Test
	void deleteRemovesTheWholeArtifactAndIgnoresMissingOnes() throws IOException {
		storage.put("artifact-0004", "index.html", text("x"));
		storage.put("artifact-0004", "a/b/c.txt", text("y"));

		storage.delete("artifact-0004");
		storage.delete("artifact-0005");

		assertThat(storage.exists("artifact-0004")).isFalse();
	}

}
