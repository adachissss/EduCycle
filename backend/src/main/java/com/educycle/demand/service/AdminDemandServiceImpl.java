package com.educycle.demand.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.dto.DemandDto;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.UserNotifier;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.platform.domain.MeetingPlace;
import com.educycle.infrastructure.platform.repository.MeetingPlaceRepository;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link AdminDemandService} 的 Spring 实现。 */
@Service("adminDemandService")
public class AdminDemandServiceImpl implements AdminDemandService {

    private final RentalDemandRepository demandRepository;
    private final CategoryRepository categoryRepository;
    private final AppUserRepository userRepository;
    private final MeetingPlaceRepository meetingPlaceRepository;
    private final UserNotifier notifier;
    private final AuditService auditService;

    public AdminDemandServiceImpl(RentalDemandRepository demandRepository,
                                  CategoryRepository categoryRepository,
                                  AppUserRepository userRepository,
                                  MeetingPlaceRepository meetingPlaceRepository,
                                  UserNotifier notifier,
                                  AuditService auditService) {
        this.demandRepository = demandRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.meetingPlaceRepository = meetingPlaceRepository;
        this.notifier = notifier;
        this.auditService = auditService;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<DemandDto.AdminListItem> listPage(String status, PageQuery query) {
        DemandStatus parsed = status == null || status.isBlank() ? null
                : DemandStatus.valueOf(status.trim().toUpperCase(java.util.Locale.ROOT));
        Page<RentalDemand> page = demandRepository.adminPage(parsed, query.toPageable());
        List<DemandDto.AdminListItem> items = new ArrayList<>();
        for (RentalDemand d : page.getContent()) {
            items.add(new DemandDto.AdminListItem(
                    String.valueOf(d.getId()), d.getTitle(), categoryName(d.getCategoryId()),
                    d.getStartDate(), d.getReturnDate(), d.getMaxDailyRentCents(),
                    d.getStatus().name(), d.getReviewReason(),
                    userRepository.findById(d.getPublisherId()).map(AppUser::getNickname).orElse(""),
                    d.getCreatedAt()));
        }
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public DemandDto.AdminDetailResponse detail(long demandId) {
        RentalDemand demand = demandRepository.findById(demandId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
        AppUser publisher = userRepository.findById(demand.getPublisherId()).orElse(null);
        String placeName = demand.getMeetingPlaceText() != null && !demand.getMeetingPlaceText().isBlank()
                ? demand.getMeetingPlaceText()
                : (demand.getMeetingPlaceId() == null ? null
                : meetingPlaceRepository.findById(demand.getMeetingPlaceId())
                        .map(MeetingPlace::getName)
                        .orElse(null));
        String reviewerName = demand.getReviewedBy() == null ? null
                : userRepository.findById(demand.getReviewedBy()).map(AppUser::getNickname).orElse(null);
        return new DemandDto.AdminDetailResponse(
                String.valueOf(demand.getId()), demand.getTitle(), demand.getPurpose(),
                demand.getCategoryId() == null ? null : String.valueOf(demand.getCategoryId()),
                categoryName(demand.getCategoryId()),
                demand.getStartDate(), demand.getReturnDate(), demand.getMaxDailyRentCents(),
                stringAttrs(demand.getRequiredAttrs()), demand.getDepositBudgetCents(), placeName,
                demand.getExpiresAt(), demand.getStatus().name(), demand.getReviewReason(),
                reviewerName, demand.getReviewedAt(),
                publisher == null ? null
                        : new DemandDto.Publisher(String.valueOf(publisher.getId()),
                        publisher.getNickname(),
                        publisher.getAvatarFileId() == null
                                ? null : String.valueOf(publisher.getAvatarFileId())),
                demand.getCreatedAt());
    }

    @Override
    @Transactional
    public String approve(long actorId, long demandId) {
        RentalDemand demand = requirePending(demandId);
        demand.setStatus(DemandStatus.ACTIVE);
        demand.setReviewedBy(actorId);
        demand.setReviewedAt(Instant.now());
        demandRepository.save(demand);
        auditService.record(actorId, AuditActions.DEMAND_APPROVE, "demand", demandId);
        notifyPublisher(demand, "DEMAND_APPROVED", "DEMAND_APPROVED:" + demandId + ":"
                        + Instant.now().toEpochMilli(),
                "求租需求已通过", "「" + demand.getTitle() + "」的求租需求审核通过，开始为你匹配商品。");
        return demand.getStatus().name();
    }

    @Override
    @Transactional
    public String reject(long actorId, long demandId, String reason) {
        RentalDemand demand = requirePending(demandId);
        demand.setStatus(DemandStatus.DRAFT);
        demand.setReviewReason(reason == null ? "" : reason.trim());
        demand.setReviewedBy(actorId);
        demand.setReviewedAt(Instant.now());
        demandRepository.save(demand);
        auditService.record(actorId, AuditActions.DEMAND_REJECT, "demand", demandId, reason, null);
        notifyPublisher(demand, "DEMAND_REJECTED", "DEMAND_REJECTED:" + demandId + ":"
                        + Instant.now().toEpochMilli(),
                "求租需求被驳回", "「" + demand.getTitle() + "」的求租需求被驳回，原因："
                        + (reason == null ? "" : reason.trim()) + "，可修改后重新提交。");
        return demand.getStatus().name();
    }

    @Override
    @Transactional
    public String close(long actorId, long demandId, String reason) {
        RentalDemand demand = demandRepository.findById(demandId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
        if (demand.getStatus().terminal()) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "需求已结束");
        }
        demand.setStatus(DemandStatus.CLOSED);
        if (reason != null && !reason.isBlank()) {
            demand.setReviewReason(reason.trim());
        }
        demandRepository.save(demand);
        auditService.record(actorId, AuditActions.DEMAND_CLOSE, "demand", demandId, reason, null);
        notifyPublisher(demand, "DEMAND_CLOSED", "DEMAND_CLOSED:" + demandId + ":"
                        + Instant.now().toEpochMilli(),
                "求租需求已关闭", "「" + demand.getTitle() + "」的求租需求已被平台关闭"
                        + (reason == null || reason.isBlank() ? "" : "，原因：" + reason.trim()) + "。");
        return demand.getStatus().name();
    }

    private RentalDemand requirePending(long demandId) {
        RentalDemand demand = demandRepository.findById(demandId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
        if (demand.getStatus() != DemandStatus.PENDING) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "仅待审核的需求可执行该操作");
        }
        return demand;
    }

    private void notifyPublisher(RentalDemand demand, String type, String eventKey,
                                 String title, String body) {
        notifier.notify(new NotificationEvent(demand.getPublisherId(), type, eventKey,
                title, body, "DEMAND", demand.getId()));
    }

    private String categoryName(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .map(c -> c.getName())
                .orElse("");
    }

    private static Map<String, String> stringAttrs(Map<String, ?> attrs) {
        Map<String, String> result = new LinkedHashMap<>();
        if (attrs == null) {
            return result;
        }
        for (Map.Entry<String, ?> e : attrs.entrySet()) {
            if (e.getValue() != null) {
                result.put(e.getKey(), String.valueOf(e.getValue()));
            }
        }
        return result;
    }
}
