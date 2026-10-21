package com.educycle.demand.service;

import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.UserNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/** 求租需求到期（08 §1）：ACTIVE 且超过有效期 → EXPIRED，并通知发布者。 */
@Service
public class DemandExpiryTask {

    private static final Logger log = LoggerFactory.getLogger(DemandExpiryTask.class);

    private final RentalDemandRepository demandRepository;
    private final UserNotifier notifier;

    public DemandExpiryTask(RentalDemandRepository demandRepository, UserNotifier notifier) {
        this.demandRepository = demandRepository;
        this.notifier = notifier;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    @Transactional
    public void expireDemands() {
        Instant now = Instant.now();
        List<RentalDemand> expired =
                demandRepository.findByStatusAndExpiresAtBefore(DemandStatus.ACTIVE, now);
        for (RentalDemand d : expired) {
            d.setStatus(DemandStatus.EXPIRED);
            demandRepository.save(d);
            notifier.notify(new NotificationEvent(d.getPublisherId(), "DEMAND_EXPIRED",
                    "DEMAND_EXPIRED:" + d.getId(), "求租需求已过期",
                    "「" + d.getTitle() + "」的求租需求已超过有效期，如需继续请重新发布。",
                    "DEMAND", d.getId()));
            log.info("求租需求 {} 已过期并通知发布者", d.getId());
        }
    }
}
