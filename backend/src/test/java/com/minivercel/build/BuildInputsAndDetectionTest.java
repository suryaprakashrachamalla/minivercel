package com.minivercel.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.minivercel.common.ApiException;
import com.minivercel.config.AppProperties;
import com.minivercel.project.BuildInputs;
import com.minivercel.project.Framework;
import com.minivercel.project.FrameworkDetector;
import com.minivercel.project.SlugGenerator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.json.JsonMapper;

/** Framework detection, input validation and URL generation. */
class BuildInputsAndDetectionTest {

	private final FrameworkDetector detector = new FrameworkDetector(JsonMapper.builder().build());

	@Test
	void frameworkIsDetectedFromDeclaredDependencies() {
		assertThat(detector.detect(null)).isEqualTo(Framework.STATIC);
		assertThat(detector.detect("not json")).isEqualTo(Framework.STATIC);
		assertThat(detector.detect("{\"name\":\"lib\"}")).isEqualTo(Framework.STATIC);
		assertThat(detector.detect("{\"devDependencies\":{\"vite\":\"5\"}}")).isEqualTo(Framework.VITE);
		assertThat(detector.detect("{\"dependencies\":{\"react-scripts\":\"5\"}}"))
			.isEqualTo(Framework.CREATE_REACT_APP);
		// A Vite project that still lists react-scripts is built with Vite.
		assertThat(detector.detect("{\"dependencies\":{\"react-scripts\":\"5\",\"vite\":\"5\"}}"))
			.isEqualTo(Framework.VITE);
	}

	@Test
	void frameworkDefaults() {
		assertThat(FrameworkDetector.defaultBuildCommand(Framework.STATIC)).isNull();
		assertThat(FrameworkDetector.defaultBuildCommand(Framework.VITE)).isEqualTo("npm run build");
		assertThat(FrameworkDetector.defaultOutputDirectory(Framework.VITE)).isEqualTo("dist");
		assertThat(FrameworkDetector.defaultOutputDirectory(Framework.CREATE_REACT_APP)).isEqualTo("build");
		assertThat(FrameworkDetector.defaultOutputDirectory(Framework.STATIC)).isEqualTo(".");
	}

	@ParameterizedTest
	@ValueSource(strings = { "../../etc", "/etc", "dist/../../x", "-rf", "dist;rm -rf /", "a b" })
	void unsafeOutputDirectoriesAreRejected(String value) {
		assertThatThrownBy(() -> BuildInputs.normalizeOutputDirectory(value)).isInstanceOf(ApiException.class);
	}

	@Test
	void safeOutputDirectoriesAreAccepted() {
		assertThat(BuildInputs.normalizeOutputDirectory(" dist ")).isEqualTo("dist");
		assertThat(BuildInputs.normalizeOutputDirectory("apps/web/build")).isEqualTo("apps/web/build");
		assertThat(BuildInputs.normalizeOutputDirectory("")).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "--upload-pack=touch /tmp/x", "main..dev", "feature branch", "a;b", "" })
	void unsafeBranchesAreRejected(String value) {
		assertThatThrownBy(() -> BuildInputs.requireBranch(value)).isInstanceOf(ApiException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "owner", "owner/repo/extra", "../repo", "owner/..", "owner/re po", "owner/repo.git;id" })
	void malformedRepositoryNamesAreRejected(String value) {
		assertThatThrownBy(() -> BuildInputs.requireRepoFullName(value)).isInstanceOf(ApiException.class);
	}

	@Test
	void commandsMustBeASingleLine() {
		assertThat(BuildInputs.normalizeCommand("  npm run build  ", "Build")).isEqualTo("npm run build");
		assertThat(BuildInputs.normalizeCommand(" ", "Build")).isNull();
		assertThatThrownBy(() -> BuildInputs.normalizeCommand("a\nb", "Build")).isInstanceOf(ApiException.class);
	}

	@Test
	void slugsAreDnsSafe() {
		assertThat(SlugGenerator.slugify("My Portfolio!")).isEqualTo("my-portfolio");
		assertThat(SlugGenerator.slugify("../../Etc")).isEqualTo("etc");
		assertThat(SlugGenerator.slugify("!!!")).isEqualTo("project");
		assertThat(SlugGenerator.slugify("x".repeat(80))).hasSize(40);
		assertThat(SlugGenerator.randomSuffix(7)).matches("[a-z0-9]{7}");
	}

	@Test
	void deploymentUrlsOmitDefaultPorts() {
		assertThat(new AppProperties.Hosting("http", "localhost", 8088, "txt").urlFor("site-abc"))
			.isEqualTo("http://site-abc.localhost:8088");
		assertThat(new AppProperties.Hosting("https", "minivercel.app", 443, "txt").urlFor("site"))
			.isEqualTo("https://site.minivercel.app");
		assertThat(new AppProperties.Hosting("http", "example.com", 80, "txt").urlFor("site"))
			.isEqualTo("http://site.example.com");
	}

}
