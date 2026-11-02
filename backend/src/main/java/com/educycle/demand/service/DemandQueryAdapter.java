package com.educycle.demand.service;

import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.common.DemandQueryPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/** 05 发起约定 → 08 求租的适配：真实实现让位 PlaceholderAdapters 占位 Bean。 */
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

    @Override
    @Transactional(readOnly = true)
    public Optional<DemandRef> findDemand(long demandId) {
        return demandRepository.findById(demandId)
                .map(d -> new DemandRef(d.getId(), d.getTitle(), d.getStatus().name(), d.getPublisherId()));
    }

    @Override
    @Transactional(readOnly = true)
    public String unavailableReason(long demandId) {
        return demandRepository.findById(demandId)
                .map(d -> switch (d.getStatus()) {
                    case RESOLVED -> "该求租已成交，不能再发起约定";
                    case CLOSED -> "该求租已关闭，不能再发起约定";
                    case EXPIRED -> "该求租已过期，不能再发起约定";
                    default -> d.getExpiresAt().isAfter(Instant.now())
                            ? "求租需求当前不可用"
                            : "该求租已过期，不能再发起约定";
                })
                .orElse("求租需求不存在");
    }
}
