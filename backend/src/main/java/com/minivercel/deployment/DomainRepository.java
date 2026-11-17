package com.minivercel.deployment;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DomainRepository extends JpaRepository<Domain, UUID> {

	boolean existsByHostname(String hostname);

	Optional<Domain> findByProjectIdAndType(UUID projectId, DomainType type);

	/** Hostname to artifact in one query. The hosting layer asks this on every request. */
	@Query("""
			select a.storageKey from Domain d, DeploymentArtifact a
			where a.deployment = d.deployment and d.hostname = :hostname""")
	Optional<String> findArtifactKeyByHostname(@Param("hostname") String hostname);

}
