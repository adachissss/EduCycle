package com.educycle.demand.service;

import com.educycle.demand.domain.DemandContact;
import com.educycle.demand.domain.DemandContactStatus;
import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.repository.DemandContactRepository;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.common.DemandCompletionPort;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.UserNotifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 求租完成联动（08 §4.3）：订单完成 → 需求 RESOLVED、成交联系记录 ORDERED、
 * 其他物主联系记录 CLOSED 并收到“该求租已结束”通知；返回其他会话供 05 取消未终态订单。
 */
@Service
public class DemandCompletionAdapter implements DemandCompletionPort {

    private final RentalDemandRepository demandRepository;
    private final DemandContactRepository contactRepository;
    private final UserNotifier notifier;

    public DemandCompletionAdapter(RentalDemandRepository demandRepository,
                                   DemandContactRepository contactRepository,
                                   UserNotifier notifier) {
        this.demandRepository = demandRepository;
        this.contactRepository = contactRepository;
        this.notifier = notifier;
    }

    @Override
    @Transactional
    public ResolveOutcome onOrderCompleted(long demandId, long completedOrderId, long ownerId) {
        RentalDemand demand = demandRepository.findById(demandId).orElse(null);
        if (demand == null) {
            return null;
        }
        if (demand.getStatus() == DemandStatus.ACTIVE) {
            demand.setStatus(DemandStatus.RESOLVED);
            demand.setResolvedAt(Instant.now());
            demandRepository.save(demand);
        }
        List<OtherContact> others = new ArrayList<>();
        for (DemandContact c : contactRepository.findByDemandIdOrderByCreatedAtDesc(demandId)) {
            if (c.getOwnerId().equals(ownerId)) {
                c.setStatus(DemandContactStatus.ORDERED);
                c.setOrderId(completedOrderId);
            } else {
                if (c.getStatus() != DemandContactStatus.CLOSED) {
                    c.setStatus(DemandContactStatus.CLOSED);
                    notifier.notify(new NotificationEvent(c.getOwnerId(), "DEMAND_RESOLVED",
                            "DEMAND_RESOLVED:" + c.getId(), "该求租已结束",
                            "求租「" + demand.getTitle() + "」已通过其他物主成交，你的会话已结束（仍可聊天）。",
                            "DEMAND", demandId));
                }
                others.add(new OtherContact(c.getOwnerId(), c.getConversationId()));
            }
            contactRepository.save(c);
        }
        return new ResolveOutcome(demand.getTitle(), others);
    }
}
