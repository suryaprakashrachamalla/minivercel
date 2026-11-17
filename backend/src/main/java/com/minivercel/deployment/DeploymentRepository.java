package com.minivercel.deployment;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Status changes are single conditional UPDATE statements ("set X where status is still Y").
 * The database decides atomically who wins a race, e.g. between a worker finishing a build and
 * a user cancelling it; the caller learns the outcome from the affected row count.
 */
public interface DeploymentRepository extends JpaRepository<Deployment, UUID> {

	@Query("select d from Deployment d join fetch d.project p where d.id = :id and p.owner.id = :ownerId")
	Optional<Deployment> findOwned(@Param("id") UUID id, @Param("ownerId") UUID ownerId);

	@Query(value = "select d from Deployment d join fetch d.project p where p.id = :projectId",
			countQuery = "select count(d) from Deployment d where d.project.id = :projectId")
	Page<Deployment> findByProject(@Param("projectId") UUID projectId, Pageable pageable);

	Optional<Deployment> findFirstByProjectIdOrderByQueuedAtDesc(UUID projectId);

	@Query("select d from Deployment d join fetch d.project p where p.owner.id = :ownerId order by d.queuedAt desc")
	List<Deployment> findRecentByOwner(@Param("ownerId") UUID ownerId, Pageable pageable);

	@Query("select count(d) from Deployment d where d.project.owner.id = :ownerId")
	long countByOwner(@Param("ownerId") UUID ownerId);

	@Query("select count(d) from Deployment d where d.project.owner.id = :ownerId and d.status in :statuses")
	long countByOwnerAndStatusIn(@Param("ownerId") UUID ownerId,
			@Param("statuses") Collection<DeploymentStatus> statuses);

	@Query("select d.status from Deployment d where d.id = :id")
	Optional<DeploymentStatus> findStatus(@Param("id") UUID id);

	/** A newer push to the same branch makes builds still waiting in the queue pointless. */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			update Deployment d set d.status = :cancelled, d.finishedAt = :now, d.errorMessage = :reason
			where d.project.id = :projectId and d.branch = :branch and d.status = :queued""")
	int supersedeQueued(@Param("projectId") UUID projectId, @Param("branch") String branch,
			@Param("now") Instant now, @Param("reason") String reason, @Param("queued") DeploymentStatus queued,
			@Param("cancelled") DeploymentStatus cancelled);

	/** Worker takes ownership. Returns 0 if the deployment is no longer QUEUED. */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			update Deployment d set d.status = :cloning, d.startedAt = :now, d.heartbeatAt = :now,
				d.attempt = d.attempt + 1, d.errorMessage = null
			where d.id = :id and d.status = :queued""")
	int claim(@Param("id") UUID id, @Param("now") Instant now, @Param("queued") DeploymentStatus queued,
			@Param("cloning") DeploymentStatus cloning);

	/** Moves between in-progress states. Returns 0 if the deployment was cancelled or finished. */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("update Deployment d set d.status = :status, d.heartbeatAt = :now where d.id = :id and d.status in :from")
	int advance(@Param("id") UUID id, @Param("status") DeploymentStatus status, @Param("now") Instant now,
			@Param("from") Collection<DeploymentStatus> from);

	/** Moves into a terminal state. Returns 0 if it already reached one. */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			update Deployment d set d.status = :status, d.finishedAt = :now, d.errorMessage = :error
			where d.id = :id and d.status in :from""")
	int finish(@Param("id") UUID id, @Param("status") DeploymentStatus status, @Param("error") String error,
			@Param("now") Instant now, @Param("from") Collection<DeploymentStatus> from);

	/** Hands a running deployment back to the queue for another attempt. */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("update Deployment d set d.status = :queued, d.heartbeatAt = null where d.id = :id and d.status in :from")
	int requeue(@Param("id") UUID id, @Param("queued") DeploymentStatus queued,
			@Param("from") Collection<DeploymentStatus> from);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("update Deployment d set d.heartbeatAt = :now where d.id = :id")
	int heartbeat(@Param("id") UUID id, @Param("now") Instant now);

	@Query("select d from Deployment d where d.status in :running and d.heartbeatAt < :before")
	List<Deployment> findStale(@Param("running") Collection<DeploymentStatus> running,
			@Param("before") Instant before);

	@Query("select d.id from Deployment d where d.status = :queued and d.queuedAt < :before")
	List<UUID> findQueuedBefore(@Param("queued") DeploymentStatus queued, @Param("before") Instant before);

}
