package com.minivercel.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import com.minivercel.config.AppProperties;
import com.minivercel.crypto.SecretCipher;
import com.minivercel.webhook.WebhookSignature;

import org.junit.jupiter.api.Test;

/** Encryption at rest and webhook signature verification. */
class SecurityPrimitivesTest {

	private static SecretCipher cipher(String keyMaterial) {
		String key = Base64.getEncoder().encodeToString(keyMaterial.getBytes(StandardCharsets.UTF_8));
		return new SecretCipher(new AppProperties(new AppProperties.Jwt("x".repeat(32), Duration.ofHours(1)), key,
				null, null, null, null, null, null, null));
	}

	private final SecretCipher cipher = cipher("0123456789abcdef0123456789abcdef");

	@Test
	void encryptionRoundTripsAndUsesAFreshNonceEachTime() {
		String first = cipher.encrypt("ghp_secret");
		String second = cipher.encrypt("ghp_secret");

		assertThat(first).isNotEqualTo(second).doesNotContain("ghp_secret");
		assertThat(cipher.decrypt(first)).isEqualTo("ghp_secret");
		assertThat(cipher.decrypt(second)).isEqualTo("ghp_secret");
	}

	@Test
	void tamperedCiphertextOrWrongKeyFailsInsteadOfReturningGarbage() {
		String encrypted = cipher.encrypt("value");
		byte[] bytes = Base64.getDecoder().decode(encrypted);
		bytes[bytes.length - 1] ^= 1;

		assertThatThrownBy(() -> cipher.decrypt(Base64.getEncoder().encodeToString(bytes)))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> cipher("ffffffffffffffffffffffffffffffff").decrypt(encrypted))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void encryptionKeyMustBe32Bytes() {
		assertThatThrownBy(() -> cipher("too-short")).hasMessageContaining("32 bytes");
	}

	@Test
	void webhookSignatureMatchesGithubsFormat() {
		byte[] body = "{\"zen\":\"Keep it logically awesome.\"}".getBytes(StandardCharsets.UTF_8);
		String signature = WebhookSignature.sign("secret", body);

		assertThat(signature).startsWith("sha256=").hasSize(7 + 64);
		assertThat(WebhookSignature.matches("secret", body, signature)).isTrue();
		assertThat(WebhookSignature.matches("other", body, signature)).isFalse();
		assertThat(WebhookSignature.matches("secret", "{}".getBytes(StandardCharsets.UTF_8), signature)).isFalse();
		assertThat(WebhookSignature.matches("secret", body, signature.replace("sha256=", "sha1="))).isFalse();
		assertThat(WebhookSignature.matches("secret", body, null)).isFalse();
	}

	@Test
	void webhookSignatureKnownAnswer() {
		// Well-known HMAC-SHA256 test vector: proves the secret is the key and the raw bytes the message.
		assertThat(WebhookSignature.sign("key", "The quick brown fox jumps over the lazy dog"
			.getBytes(StandardCharsets.UTF_8)))
			.isEqualTo("sha256=f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8");
	}

}
