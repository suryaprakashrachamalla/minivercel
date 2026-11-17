package com.minivercel.envvar;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EnvironmentVariableRepository extends JpaRepository<EnvironmentVariable, UUID> {

	List<EnvironmentVariable> findByProjectIdOrderByKey(UUID projectId);

	Optional<EnvironmentVariable> findByProjectIdAndKey(UUID projectId, String key);

	long countByProjectId(UUID projectId);

}
