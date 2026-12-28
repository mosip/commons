package io.mosip.kernel.uingenerator.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import io.mosip.kernel.uingenerator.entity.UinEntity;

/**
 * Repository having function to count free uins and find an unused uin
 * 
 * @author Dharmesh Khandelwal
 * @since 1.0.0
 *
 */
@Repository
public interface UinRepository extends JpaRepository<UinEntity, String> {

	/**
	 * Finds the number of free uins,
	 * 
	 * @param status status of the uin
	 * 
	 * @return the number of free uins
	 */
	public long countByStatus(String status);

	/**
	 * Locks and returns one UIN with the given status for issue.
	 * <p>
	 * {@code FOR UPDATE SKIP LOCKED} lets concurrent replicas skip rows already
	 * locked in another transaction. {@code null} means no unlocked row was
	 * visible; {@link io.mosip.kernel.uingenerator.service.impl.UinServiceImpl#getUin}
	 * retries before treating that as pool exhaustion.
	 * </p>
	 *
	 * @param status status of the uin
	 * @return an unused uin, or {@code null} when none remain unlocked
	 */
	@Query(value = "select uu.uin, uu.cr_by, uu.cr_dtimes, uu.del_dtimes, uu.is_deleted, uu.upd_by, uu.upd_dtimes, uu.uin_status from kernel.uin uu where uu.uin_status=? limit 1 FOR UPDATE SKIP LOCKED", nativeQuery = true)
	public UinEntity findFirstByStatus(String status);

	/**
	 * Waits for a locked UNUSED row instead of skipping it. Used only after
	 * {@link #findFirstByStatus(String)} retries return nothing, so
	 * {@code UIN_NOT_FOUND} is not returned while an unused UIN still exists.
	 *
	 * @param status status of the uin
	 * @return an unused uin, or {@code null} when the pool is empty
	 */
	@Query(value = "select uu.uin, uu.cr_by, uu.cr_dtimes, uu.del_dtimes, uu.is_deleted, uu.upd_by, uu.upd_dtimes, uu.uin_status from kernel.uin uu where uu.uin_status=? limit 1 FOR UPDATE", nativeQuery = true)
	public UinEntity findFirstByStatusWaiting(String status);

	/**
	 * find a UIN in pool
	 * 
	 * @param uin pass uin as param
	 * 
	 * @return an unused uin
	 */
	public UinEntity findByUin(String uin);

	/**
	 * Updates lifecycle status and audit columns for {@code uin}.
	 *
	 * @param status      new lifecycle status
	 * @param contextUser updated-by user
	 * @param uptimes     update timestamp
	 * @param uin         identifier to update
	 */
	@Modifying
	@Query(value = "UPDATE kernel.uin SET uin_status=:status, upd_by=:contextUser, upd_dtimes=:uptimes where uin=:uin", nativeQuery = true)
	public void updateStatus(@Param("status") String status, @Param("contextUser") String contextUser,
			@Param("uptimes") LocalDateTime uptimes, @Param("uin") String uin);

	/**
	 * Sets status only when the row is still {@code ISSUED}, so concurrent assign
	 * and release cannot both succeed.
	 *
	 * @param status      {@code ASSIGNED} or {@code UNUSED}
	 * @param contextUser updated-by user
	 * @param uptimes     update timestamp
	 * @param uin         identifier to update
	 * @return {@code 1} when the row was still {@code ISSUED}, otherwise {@code 0}
	 */
	@Modifying
	@Query(value = "UPDATE kernel.uin SET uin_status=:status, upd_by=:contextUser, upd_dtimes=:uptimes where uin=:uin AND uin_status='ISSUED'", nativeQuery = true)
	public int updateStatusIfIssued(@Param("status") String status, @Param("contextUser") String contextUser,
			@Param("uptimes") LocalDateTime uptimes, @Param("uin") String uin);
	
	/**
	 * Returns up to {@code pageSize} UINs in {@code status}.
	 *
	 * @param status   lifecycle status
	 * @param pageSize maximum rows
	 * @return matching entities
	 */
	@Query(value = "select uu.uin, uu.cr_by, uu.cr_dtimes, uu.del_dtimes, uu.is_deleted, uu.upd_by, uu.upd_dtimes, uu.uin_status from kernel.uin uu where uu.uin_status=:status LIMIT :pageSize", nativeQuery = true)
	public List<UinEntity> findByStatus(@Param("status") String status, @Param("pageSize") int pageSize);
	
	/**
	 * Counts non-deleted UINs in {@code status}.
	 *
	 * @param status lifecycle status
	 * @return row count
	 */
	long countByStatusAndIsDeletedFalse(String status);

	/**
	 * Counts at most {@code limit} non-deleted rows in {@code status} so pool checks
	 * do not {@code COUNT(*)} the full unused table.
	 *
	 * @param status lifecycle status
	 * @param limit  maximum rows to count (typically the unused threshold)
	 * @return {@code min(actual non-deleted count, limit)}
	 */
	@Query(value = "SELECT COUNT(*) FROM (SELECT 1 FROM kernel.uin uu WHERE uu.uin_status = :status AND (uu.is_deleted = false OR uu.is_deleted IS NULL) LIMIT :limit) t", nativeQuery = true)
	long countByStatusLimited(@Param("status") String status, @Param("limit") long limit);
}