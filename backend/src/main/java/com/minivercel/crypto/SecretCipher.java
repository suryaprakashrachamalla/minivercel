package com.minivercel.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.minivercel.config.AppProperties;

import org.springframework.stereotype.Component;

/**
 * Encrypts secrets at rest with AES-256-GCM. GCM is authenticated encryption: a tampered
 * ciphertext fails to decrypt instead of yielding garbage. Each value gets a fresh random
 * 12-byte nonce, stored in front of the ciphertext.
 */
@Component
public class SecretCipher {

	private static final int NONCE_BYTES = 12;

	private static final int TAG_BITS = 128;

	private final SecretKey key;

	private final SecureRandom random = new SecureRandom();

	public SecretCipher(AppProperties properties) {
		byte[] raw;
		try {
			raw = Base64.getDecoder().decode(properties.encryptionKey().trim());
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("APP_ENCRYPTION_KEY must be valid Base64", ex);
		}
		if (raw.length != 32) {
			throw new IllegalStateException("APP_ENCRYPTION_KEY must decode to exactly 32 bytes");
		}
		this.key = new SecretKeySpec(raw, "AES");
	}

	public String encrypt(String plaintext) {
		try {
			byte[] nonce = new byte[NONCE_BYTES];
			random.nextBytes(nonce);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
			byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
			ByteBuffer out = ByteBuffer.allocate(nonce.length + ciphertext.length).put(nonce).put(ciphertext);
			return Base64.getEncoder().encodeToString(out.array());
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Encryption failed", ex);
		}
	}

	public String decrypt(String encoded) {
		try {
			byte[] all = Base64.getDecoder().decode(encoded);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, NONCE_BYTES));
			byte[] plaintext = cipher.doFinal(all, NONCE_BYTES, all.length - NONCE_BYTES);
			return new String(plaintext, StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException | IllegalArgumentException ex) {
			throw new IllegalStateException("Decryption failed: wrong key or corrupted value", ex);
		}
	}

}
