package com.educycle.demand.service;

import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.common.DemandQueryPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** 05 下单 → 08 求租的适配：真实实现让位 PlaceholderAdapters 占位 Bean。 */
@Service
public class DemandQueryAdapter implements DemandQueryPort {

    private final RentalDemandRepository demandRepository;

    public DemandQueryAdapter(RentalDemandRepository demandRepository) {
        this.demandRepository = demandRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isOrderableDemand(long demandId, long userId) {
        return demandRepository.findById(demandId)
                .map(d -> d.getStatus() == DemandStatus.ACTIVE
                        && d.getExpiresAt().isAfter(Instant.now())
                        && d.getPublisherId().equals(userId))
                .orElse(false);
    }
}
