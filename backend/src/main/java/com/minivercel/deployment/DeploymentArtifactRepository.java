package com.minivercel.deployment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeploymentArtifactRepository extends JpaRepository<DeploymentArtifact, UUID> {

	Optional<DeploymentArtifact> findByDeploymentId(UUID deploymentId);

	@Query("select a.storageKey from DeploymentArtifact a where a.deployment.project.id = :projectId")
	List<String> findStorageKeysByProjectId(@Param("projectId") UUID projectId);

	@Query("""
			select coalesce(sum(a.sizeBytes), 0) from DeploymentArtifact a
			where a.deployment.project.owner.id = :ownerId""")
	long sumSizeByOwner(@Param("ownerId") UUID ownerId);

}
