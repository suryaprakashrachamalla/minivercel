package com.minivercel.github;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubAccountRepository extends JpaRepository<GithubAccount, UUID> {

	Optional<GithubAccount> findByUserId(UUID userId);

	Optional<GithubAccount> findByGithubUserId(long githubUserId);

}
