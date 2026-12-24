
package io.mosip.kernel.uingenerator.service.impl;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import jakarta.annotation.PostConstruct;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
import io.mosip.kernel.uingenerator.repository.UinRepository;
import io.mosip.kernel.uingenerator.repository.UinRepositoryAssigned;
import io.mosip.kernel.uingenerator.service.UinService;
import io.mosip.kernel.uingenerator.util.UINMetaDataUtil;
import io.mosip.kernel.uingenerator.util.UinBloomFilter;

import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import io.vertx.ext.web.RoutingContext;

@Component
public class UinServiceImpl implements UinService {

    private Logger LOGGER = LoggerFactory.getLogger(UinServiceImpl.class);

    @Autowired
    private UinRepository uinRepository;

    @Autowired
    private UinRepositoryAssigned uinRepositoryAssigned;

    @Autowired
    private UINMetaDataUtil metaDataUtil;

    @Autowired
    private VertxAuthenticationProvider authHandler;

    @Value("${mosip.kernel.uin.page.size:50000}")
    private int pageSize;

    private UinBloomFilter uinBloomFilter;

    @PostConstruct
    public void initializeBloomFilter() {
        List<String> assignedUins = uinRepositoryAssigned.findAllAssignedUins();

        uinBloomFilter = new UinBloomFilter(100_000_000L, 0.001);

        assignedUins.forEach(uinBloomFilter::add);

        LOGGER.info("Bloom Filter initialized with "
                + assignedUins.size() + " assigned UINs");
    }

    @Transactional
    @Override
    public UinResponseDto getUin(RoutingContext routingContext) {
        UinResponseDto uinResponseDto = new UinResponseDto();

        UinEntity uinBean =
                uinRepository.findFirstByStatus(UinGeneratorConstant.UNUSED);

        if (uinBean != null) {
            uinRepository.updateStatus(
                    UinGeneratorConstant.ISSUED,
                    authHandler.getContextUser(routingContext),
                    DateUtils.getUTCCurrentDateTime(),
                    uinBean.getUin());

            uinResponseDto.setUin(uinBean.getUin());
        } else {
            throw new UinNotFoundException(
                    UinGeneratorErrorCode.UIN_NOT_FOUND.getErrorCode(),
                    UinGeneratorErrorCode.UIN_NOT_FOUND.getErrorMessage());
        }

        return uinResponseDto;
    }

    @Override
    public UinStatusUpdateReponseDto updateUinStatus(
            UinEntity uinAck, RoutingContext routingContext) {

        UinStatusUpdateReponseDto uinResponseDto =
                new UinStatusUpdateReponseDto();

        UinEntity existingUin = uinRepository.findByUin(uinAck.getUin());

        if (existingUin != null) {
            if (UinGeneratorConstant.ISSUED.equals(existingUin.getStatus())) {

                metaDataUtil.setUpdateMetaData(existingUin, routingContext);

                if (UinGeneratorConstant.ASSIGNED.equals(uinAck.getStatus())) {
                    existingUin.setStatus(UinGeneratorConstant.ASSIGNED);
                    uinRepository.save(existingUin);

                } else if (UinGeneratorConstant.UNASSIGNED.equals(uinAck.getStatus())) {
                    existingUin.setStatus(UinGeneratorConstant.UNUSED);
                    uinRepository.save(existingUin);

                } else {
                    throw new UinStatusNotFoundException(
                            UinGeneratorErrorCode.UIN_STATUS_NOT_FOUND.getErrorCode(),
                            UinGeneratorErrorCode.UIN_STATUS_NOT_FOUND.getErrorMessage());
                }

            } else {
                throw new UinNotIssuedException(
                        UinGeneratorErrorCode.UIN_NOT_ISSUED.getErrorCode(),
                        UinGeneratorErrorCode.UIN_NOT_ISSUED.getErrorMessage());
            }

        } else {
            throw new UinNotFoundException(
                    UinGeneratorErrorCode.UIN_NOT_FOUND.getErrorCode(),
                    UinGeneratorErrorCode.UIN_NOT_FOUND.getErrorMessage());
        }

        uinResponseDto.setUin(existingUin.getUin());
        uinResponseDto.setStatus(existingUin.getStatus());

        return uinResponseDto;
    }

    @Transactional(transactionManager = "transactionManager")
    @Override
    public synchronized void transferUin() {

        List<UinEntity> uinEntities =
                uinRepository.findByStatus(UinGeneratorConstant.ISSUED, pageSize);

        List<UinEntityAssigned> assignedEntities =
                convertUinEntitiesListToUinEntitiesAssignedList(uinEntities);

        uinRepositoryAssigned.saveAll(assignedEntities);

        synchronized (this) {
            assignedEntities.forEach(
                    entity -> uinBloomFilter.add(entity.getUin()));
        }

        uinRepository.deleteAll(uinEntities);
    }

    private List<UinEntityAssigned>
            convertUinEntitiesListToUinEntitiesAssignedList(
                    List<UinEntity> uinEntities) {

        return uinEntities.stream()
                .map(UinEntityAssigned::new)
                .collect(Collectors.toList());
    }

    @Override
    public synchronized boolean uinExist(String uin) {

        if (uin == null || uin.isBlank()) {
            return false;
        }

        if (!uinBloomFilter.mightContain(uin)) {
            return false;
        }

        Optional<UinEntityAssigned> assignedUin =
                uinRepositoryAssigned.findById(uin);

        return assignedUin.isPresent();
    }
}
