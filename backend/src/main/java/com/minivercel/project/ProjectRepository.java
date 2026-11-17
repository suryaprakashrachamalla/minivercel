package com.minivercel.project;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

	/** Ownership is part of the lookup: another user's project is simply "not found". */
	Optional<Project> findByIdAndOwnerId(UUID id, UUID ownerId);

	Page<Project> findByOwnerId(UUID ownerId, Pageable pageable);

	List<Project> findByOwnerId(UUID ownerId);

	List<Project> findByGithubRepoId(long githubRepoId);

	boolean existsByOwnerIdAndName(UUID ownerId, String name);

	boolean existsBySlug(String slug);

	long countByOwnerId(UUID ownerId);

}
