package com.minivercel.deployment;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeploymentLogRepository extends JpaRepository<DeploymentLog, Long> {

	List<DeploymentLog> findByDeploymentIdOrderBySequence(UUID deploymentId);

	List<DeploymentLog> findByDeploymentIdAndSequenceGreaterThanOrderBySequence(UUID deploymentId, int sequence,
			Pageable pageable);

	@Query("select coalesce(max(l.sequence), 0) from DeploymentLog l where l.deploymentId = :deploymentId")
	int findMaxSequence(@Param("deploymentId") UUID deploymentId);

}
