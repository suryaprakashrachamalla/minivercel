package com.minivercel.hook;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DeployHookRepository extends JpaRepository<DeployHook, UUID> {

	List<DeployHook> findByProjectIdOrderByCreatedAt(UUID projectId);

	Optional<DeployHook> findByTokenHash(String tokenHash);

	Optional<DeployHook> findByIdAndProjectId(UUID id, UUID projectId);

	long countByProjectId(UUID projectId);

}
