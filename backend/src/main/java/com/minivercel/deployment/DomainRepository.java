package com.minivercel.deployment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DomainRepository extends JpaRepository<Domain, UUID> {

	boolean existsByHostname(String hostname);

	Optional<Domain> findByHostname(String hostname);

	Optional<Domain> findByProjectIdAndType(UUID projectId, DomainType type);

	List<Domain> findByProjectIdAndTypeOrderByCreatedAt(UUID projectId, DomainType type);

	Optional<Domain> findByProjectIdAndTypeAndBranch(UUID projectId, DomainType type, String branch);

	/** Hostname to artifact in one query. The hosting layer asks this on every request. */
	@Query("""
			select a.storageKey from Domain d, DeploymentArtifact a
			where a.deployment = d.deployment and d.hostname = :hostname and d.verified = true""")
	Optional<String> findArtifactKeyByHostname(@Param("hostname") String hostname);

	@Query("""
			select new com.minivercel.deployment.HostRoute(
				a.storageKey, p.id, d.type, p.protection, p.protectionPasswordHash)
			from Domain d join d.project p, DeploymentArtifact a
			where a.deployment = d.deployment and d.hostname = :hostname and d.verified = true""")
	Optional<HostRoute> findRoute(@Param("hostname") String hostname);

	/** Every hostname currently serving this deployment (its own URL, aliases, production domains). */
	@Query("select d.hostname from Domain d where d.deployment.id = :deploymentId and d.verified = true order by d.type")
	List<String> findHostnamesByDeploymentId(@Param("deploymentId") UUID deploymentId);

	/** Custom domains (verified or not) repoint to the new production deployment. */
	@Query("select d from Domain d where d.project.id = :projectId and d.type = com.minivercel.deployment.DomainType.CUSTOM")
	List<Domain> findCustomDomains(@Param("projectId") UUID projectId);

}
