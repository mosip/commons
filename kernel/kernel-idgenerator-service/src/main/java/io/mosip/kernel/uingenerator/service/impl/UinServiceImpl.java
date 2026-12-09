/**
 * 
 */
package io.mosip.kernel.uingenerator.service.impl;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.mosip.kernel.core.authmanager.authadapter.spi.VertxAuthenticationProvider;
import io.mosip.kernel.core.util.DateUtils;
import io.mosip.kernel.uingenerator.constant.UinGeneratorConstant;
import io.mosip.kernel.uingenerator.constant.UinGeneratorErrorCode;
import io.mosip.kernel.uingenerator.dto.UinResponseDto;
import io.mosip.kernel.uingenerator.dto.UinStatusUpdateReponseDto;
import io.mosip.kernel.uingenerator.entity.UinEntity;
import io.mosip.kernel.uingenerator.entity.UinEntityAssigned;
import io.mosip.kernel.uingenerator.exception.UinNotFoundException;
import io.mosip.kernel.uingenerator.exception.UinNotIssuedException;
import io.mosip.kernel.uingenerator.exception.UinStatusNotFoundException;
import io.mosip.kernel.idgenerator.lock.ClusterJobLock;
import io.mosip.kernel.uingenerator.repository.UinRepository;
import io.mosip.kernel.uingenerator.repository.UinRepositoryAssigned;
import io.mosip.kernel.uingenerator.service.UinService;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import io.vertx.ext.web.RoutingContext;
import org.springframework.beans.factory.annotation.Value;

/**
 * Issues unused UINs, updates status with a compare-and-set from {@code ISSUED},
 * and transfers {@code ASSIGNED} rows to {@code uin_assigned}.
 *
 * @author Dharmesh Khandelwal
 * @author Megha Tanga
 * @author Urvil Joshi
 * @since 1.0.0
 *
 */
@Component
public class UinServiceImpl implements UinService {

	private Logger LOGGER = LoggerFactory.getLogger(UinServiceImpl.class);

	/**
	 * Field for {@link #uinRepository}
	 */
	@Autowired
	private UinRepository uinRepository;
	
	@Autowired
	private UinRepositoryAssigned uinRepositoryAssigned;

	@Autowired
	private VertxAuthenticationProvider authHandler;

	@Autowired
	private ClusterJobLock clusterJobLock;
	
	/**
	 * Page size for assigned-UIN transfer ({@code mosip.kernel.uin.page.size}).
	 */
	@Value("${mosip.kernel.uin.page.size:50000}")
	private int pageSize;

	/**
	 * Times to call {@code findFirstByStatus} when SKIP LOCKED returns no row
	 * ({@code mosip.kernel.uin.fetch-retry-attempts}).
	 */
	@Value("${mosip.kernel.uin.fetch-retry-attempts:3}")
	private int fetchRetryAttempts;

	/**
	 * Pause between SKIP LOCKED retries ({@code mosip.kernel.uin.fetch-retry-backoff-ms}).
	 */
	@Value("${mosip.kernel.uin.fetch-retry-backoff-ms:50}")
	private long fetchRetryBackoffMs;

	/**
	 * Marks one {@code UNUSED} UIN as {@code ISSUED} and returns it.
	 *
	 * @param routingContext Vert.x routing context of the fetch request
	 * @return issued UIN
	 * @throws UinNotFoundException when no unused UIN remains after retries
	 */
	@Transactional
	@Override
	public UinResponseDto getUin(RoutingContext routingContext) {
		UinResponseDto uinResponseDto = new UinResponseDto();
		UinEntity uinBean = lockUnusedUin();
		if (uinBean != null) {
			uinRepository.updateStatus(UinGeneratorConstant.ISSUED, authHandler.getContextUser(routingContext),
					DateUtils.getUTCCurrentDateTime(), uinBean.getUin());
			uinResponseDto.setUin(uinBean.getUin());
		} else {
			throw new UinNotFoundException(UinGeneratorErrorCode.UIN_NOT_FOUND.getErrorCode(),
					UinGeneratorErrorCode.UIN_NOT_FOUND.getErrorMessage());
		}
		return uinResponseDto;
	}

	/**
	 * Selects one {@code UNUSED} UIN with {@code SKIP LOCKED}, then waits with
	 * {@code FOR UPDATE} if every unlocked attempt missed so a still-locked unused
	 * row is not reported as pool exhaustion.
	 *
	 * @return locked pool entity, or {@code null} when none remain
	 */
	private UinEntity lockUnusedUin() {
		int attempts = Math.max(fetchRetryAttempts, 1);
		for (int attempt = 1; attempt <= attempts; attempt++) {
			UinEntity entity = uinRepository.findFirstByStatus(UinGeneratorConstant.UNUSED);
			if (entity != null) {
				return entity;
			}
			if (attempt < attempts && fetchRetryBackoffMs > 0) {
				try {
					Thread.sleep(fetchRetryBackoffMs);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					return uinRepository.findFirstByStatusWaiting(UinGeneratorConstant.UNUSED);
				}
			}
		}
		return uinRepository.findFirstByStatusWaiting(UinGeneratorConstant.UNUSED);
	}

	

	/**
	 * Updates UIN status from {@code ISSUED} to {@code ASSIGNED} or {@code UNUSED}.
	 *
	 * @param uinAck         entity carrying the UIN and target status
	 * @param routingContext Vert.x routing context of the update request
	 * @return updated UIN and status
	 * @throws UinNotFoundException       when the UIN is unknown
	 * @throws UinNotIssuedException      when the UIN is not {@code ISSUED}
	 * @throws UinStatusNotFoundException when the target status is invalid
	 */
	@Transactional
	@Override
	public UinStatusUpdateReponseDto updateUinStatus(UinEntity uinAck, RoutingContext routingContext) {
		UinStatusUpdateReponseDto uinResponseDto = new UinStatusUpdateReponseDto();
		UinEntity existingUin = uinRepository.findByUin(uinAck.getUin());
		if (existingUin == null) {
			throw new UinNotFoundException(UinGeneratorErrorCode.UIN_NOT_FOUND.getErrorCode(),
					UinGeneratorErrorCode.UIN_NOT_FOUND.getErrorMessage());
		}
		if (!UinGeneratorConstant.ISSUED.equals(existingUin.getStatus())) {
			throw new UinNotIssuedException(UinGeneratorErrorCode.UIN_NOT_ISSUED.getErrorCode(),
					UinGeneratorErrorCode.UIN_NOT_ISSUED.getErrorMessage());
		}
		String nextStatus;
		if (UinGeneratorConstant.ASSIGNED.equals(uinAck.getStatus())) {
			nextStatus = UinGeneratorConstant.ASSIGNED;
		} else if (UinGeneratorConstant.UNASSIGNED.equals(uinAck.getStatus())) {
			nextStatus = UinGeneratorConstant.UNUSED;
		} else {
			throw new UinStatusNotFoundException(UinGeneratorErrorCode.UIN_STATUS_NOT_FOUND.getErrorCode(),
					UinGeneratorErrorCode.UIN_STATUS_NOT_FOUND.getErrorMessage());
		}
		int updated = uinRepository.updateStatusIfIssued(nextStatus, authHandler.getContextUser(routingContext),
				DateUtils.getUTCCurrentDateTime(), existingUin.getUin());
		if (updated == 0) {
			throw new UinNotIssuedException(UinGeneratorErrorCode.UIN_NOT_ISSUED.getErrorCode(),
					UinGeneratorErrorCode.UIN_NOT_ISSUED.getErrorMessage());
		}
		existingUin.setStatus(nextStatus);
		uinResponseDto.setUin(existingUin.getUin());
		uinResponseDto.setStatus(existingUin.getStatus());
		return uinResponseDto;
	}

	/**
	 * Copies {@code ASSIGNED} rows to {@code uin_assigned} and deletes them from {@code uin}.
	 */
	@Transactional(transactionManager = "transactionManager")
	@Override
	public void transferUin() {
		if (!clusterJobLock.tryAcquire(ClusterJobLock.UIN_TRANSFER)) {
			return;
		}
		List<UinEntity> uinEntities=uinRepository.findByStatus(UinGeneratorConstant.ASSIGNED, pageSize);
		List<UinEntityAssigned> uinEntitiesAssined = convertUinEntitiesListToUinEntitiesAssignedList(uinEntities);
		uinRepositoryAssigned.saveAll(uinEntitiesAssined);
	    uinRepository.deleteAll(uinEntities);
	}

	/**
	 * Maps pool entities to assigned-table entities.
	 *
	 * @param uinEntities source pool rows
	 * @return assigned-table copies
	 */
	private List<UinEntityAssigned> convertUinEntitiesListToUinEntitiesAssignedList(List<UinEntity> uinEntities) {
		return uinEntities.stream()
				.map(UinEntityAssigned::new)
				.collect(Collectors.toList());
	}

	/**
	 * Returns whether {@code uin} exists in {@code uin_assigned}.
	 *
	 * @param uin identifier to look up
	 * @return {@code true} when present
	 */
	@Override
	public boolean uinExist(String uin) {
	Optional<UinEntityAssigned> uinEntityAssignedOptional=uinRepositoryAssigned.findById(uin);
	return uinEntityAssignedOptional.isPresent();
	}
	
}