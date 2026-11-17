package com.minivercel.github;

import java.util.Optional;
import java.util.UUID;

import com.minivercel.crypto.SecretCipher;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The only place a stored GitHub token is decrypted. Tokens never appear in any DTO. */
@Service
public class GithubAccountService {

	private final GithubAccountRepository accounts;

	private final SecretCipher cipher;

	public GithubAccountService(GithubAccountRepository accounts, SecretCipher cipher) {
		this.accounts = accounts;
		this.cipher = cipher;
	}

	@Transactional(readOnly = true)
	public Optional<String> tokenFor(UUID userId) {
		return accounts.findByUserId(userId).map(account -> cipher.decrypt(account.getAccessTokenEncrypted()));
	}

	@Transactional(readOnly = true)
	public Optional<GithubAccount> find(UUID userId) {
		return accounts.findByUserId(userId);
	}

}
