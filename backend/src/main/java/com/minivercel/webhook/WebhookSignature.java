package com.minivercel.webhook;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * GitHub signs each webhook body with HMAC-SHA256 using the secret we gave it when creating
 * the hook, and sends the result as {@code X-Hub-Signature-256: sha256=<hex>}. Recomputing it
 * proves the request came from GitHub and was not altered.
 */
public final class WebhookSignature {

	private static final String PREFIX = "sha256=";

	private WebhookSignature() {
	}

	public static String sign(String secret, byte[] body) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return PREFIX + HexFormat.of().formatHex(mac.doFinal(body));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
		}
	}

	public static boolean matches(String secret, byte[] body, String signatureHeader) {
		if (signatureHeader == null || !signatureHeader.startsWith(PREFIX)) {
			return false;
		}
		byte[] expected = sign(secret, body).getBytes(StandardCharsets.UTF_8);
		byte[] actual = signatureHeader.trim().getBytes(StandardCharsets.UTF_8);
		// Constant-time comparison: a normal equals() returns faster the earlier the mismatch,
		// which would let an attacker guess the signature one character at a time.
		return MessageDigest.isEqual(expected, actual);
	}

}
