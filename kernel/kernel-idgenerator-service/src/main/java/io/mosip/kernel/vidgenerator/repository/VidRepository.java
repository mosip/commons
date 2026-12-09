package io.mosip.kernel.vidgenerator.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import io.mosip.kernel.vidgenerator.entity.VidEntity;

/**
 * Spring Data repository for {@code kernel.vid}.
 */
public interface VidRepository extends JpaRepository<VidEntity, String> {

	/**
	 * Locks and returns one VID with the given status for issue.
	 * <p>
	 * {@code FOR UPDATE SKIP LOCKED} lets concurrent replicas skip rows already
	 * locked in another transaction. {@code null} means no unlocked row was
	 * visible; {@link io.mosip.kernel.vidgenerator.service.impl.VidServiceImpl#fetchVid}
	 * retries before treating that as pool exhaustion.
	 * </p>
	 *
	 * @param status lifecycle status such as {@code AVAILABLE}
	 * @return matching entity, or {@code null} when none remain unlocked
	 */
	@Query(value = "select v.vid,v.vid_status,v.expiry_dtimes,v.cr_by, v.cr_dtimes, v.del_dtimes, v.is_deleted, v.upd_by, v.upd_dtimes from kernel.vid v where v.vid_status=? limit 1 FOR UPDATE SKIP LOCKED", nativeQuery = true)
	VidEntity findFirstByStatus(String status);

	/**
	 * Counts non-deleted VIDs in {@code status}.
	 *
	 * @param status lifecycle status
	 * @return row count
	 */
	long countByStatusAndIsDeletedFalse(String status);

	/**
	 * Returns non-deleted VIDs in {@code status}.
	 *
	 * @param status lifecycle status
	 * @return matching entities
	 */
	List<VidEntity> findByStatusAndIsDeletedFalse(String status);

	/**
	 * Counts at most {@code limit} non-deleted VIDs in {@code status} so pool checks
	 * do not {@code COUNT(*)} the full unused table.
	 *
	 * @param status lifecycle status
	 * @param limit  maximum rows to count (typically the unused threshold)
	 * @return {@code min(actual count, limit)}
	 */
	@Query(value = "SELECT COUNT(*) FROM (SELECT 1 FROM kernel.vid v WHERE v.vid_status = :status AND (v.is_deleted = false OR v.is_deleted IS NULL) LIMIT :limit) t", nativeQuery = true)
	long countByStatusAndIsDeletedFalseLimited(@Param("status") String status, @Param("limit") long limit);

	/**
	 * Returns up to {@code pageSize} non-deleted VIDs in {@code status} for isolation.
	 *
	 * @param status   lifecycle status
	 * @param pageSize maximum rows
	 * @return matching entities
	 */
	@Query(value = "select v.vid,v.vid_status,v.expiry_dtimes,v.cr_by, v.cr_dtimes, v.del_dtimes, v.is_deleted, v.upd_by, v.upd_dtimes from kernel.vid v where v.vid_status=:status AND (v.is_deleted = false OR v.is_deleted IS NULL) LIMIT :pageSize", nativeQuery = true)
	List<VidEntity> findByStatusAndIsDeletedFalse(@Param("status") String status, @Param("pageSize") int pageSize);

	/**
	 * Updates lifecycle status, optional expiry, and audit columns for {@code vid}.
	 *
	 * @param status      new lifecycle status
	 * @param contextUser updated-by user
	 * @param uptimes     update timestamp
	 * @param expiry      VID expiry, or {@code null} for a perpetual VID
	 * @param vid         identifier to update
	 */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query(value = "UPDATE kernel.vid SET vid_status=:status, expiry_dtimes=:expiry, upd_by=:contextUser, upd_dtimes=:uptimes where vid=:vid", nativeQuery = true)
	void updateVid(@Param("status") String status, @Param("contextUser") String contextUser,
			@Param("uptimes") LocalDateTime uptimes, @Param("expiry") LocalDateTime expiry, @Param("vid") String vid);
}
