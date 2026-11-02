package com.educycle.trade.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Category;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.DemandQueryPort;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.SanctionCodes;
import com.educycle.infrastructure.common.SanctionQueryPort;
import com.educycle.infrastructure.common.UserNotifier;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.infrastructure.platform.domain.MeetingPlace;
import com.educycle.infrastructure.platform.domain.Notice;
import com.educycle.infrastructure.platform.repository.MeetingPlaceRepository;
import com.educycle.infrastructure.platform.repository.NoticeRepository;
import com.educycle.infrastructure.ratelimit.RateLimitScenario;
import com.educycle.infrastructure.ratelimit.RateLimiter;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.messaging.dto.ConversationDto;
import com.educycle.messaging.service.ConversationService;
import com.educycle.trade.domain.ItemOccupancy;
import com.educycle.trade.domain.OrderEvent;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.dto.OrderDto;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.OrderChangeRepository;
import com.educycle.trade.repository.ItemOccupancyRepository;
import com.educycle.trade.repository.OrderEventRepository;
import com.educycle.trade.repository.TradeOrderRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 交易核心（05 §3）：交易约定确认/拒绝/撤回、锁定占用、列表、详情。
 * 交易创建入口为会话约定（TradeAgreementService）；并发规则：先订单行锁、后商品行锁。
 */
@Service
public class TradeOrderService {

    /** 自注入代理：超时取消走独立事务（REQUIRES_NEW 须经代理生效）。 */
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private TradeOrderService self;

    private TradeOrderService self() {
        return self != null ? self : this;
    }

    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ORDER_NO_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private final TradeOrderRepository orderRepository;
    private final ItemOccupancyRepository occupancyRepository;
    private final OrderEventRepository eventRepository;
    private final OrderChangeRepository changeRepository;
    private final HandoverRecordRepository handoverRepository;
    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;
    private final AppUserRepository userRepository;
    private final FileAttachmentRepository attachmentRepository;
    private final MeetingPlaceRepository meetingPlaceRepository;
    private final NoticeRepository noticeRepository;
    private final UserNotifier notifier;
    private final RateLimiter rateLimiter;
    private final SanctionQueryPort sanctionQueryPort;
    private final ConversationService conversationService;
    private final EduCycleProperties props;
    private final DemandQueryPort demandQueryPort;
    private final com.educycle.governance.service.UserCapabilityService capabilityService;
    private final com.educycle.infrastructure.common.TradeCardMessagePort cardMessagePort;

    @PersistenceContext
    private EntityManager em;

    public TradeOrderService(TradeOrderRepository orderRepository,
                             ItemOccupancyRepository occupancyRepository,
                             OrderEventRepository eventRepository,
                             OrderChangeRepository changeRepository,
                             HandoverRecordRepository handoverRepository,
                             ItemRepository itemRepository,
                             CategoryRepository categoryRepository,
                             AppUserRepository userRepository,
                             FileAttachmentRepository attachmentRepository,
                             MeetingPlaceRepository meetingPlaceRepository,
                             NoticeRepository noticeRepository,
                             UserNotifier notifier,
                             RateLimiter rateLimiter,
                             SanctionQueryPort sanctionQueryPort,
                             ConversationService conversationService,
                             EduCycleProperties props,
                             DemandQueryPort demandQueryPort,
                             com.educycle.governance.service.UserCapabilityService capabilityService,
                             com.educycle.infrastructure.common.TradeCardMessagePort cardMessagePort) {
        this.orderRepository = orderRepository;
        this.occupancyRepository = occupancyRepository;
        this.eventRepository = eventRepository;
        this.changeRepository = changeRepository;
        this.handoverRepository = handoverRepository;
        this.itemRepository = itemRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.attachmentRepository = attachmentRepository;
        this.meetingPlaceRepository = meetingPlaceRepository;
        this.noticeRepository = noticeRepository;
        this.notifier = notifier;
        this.rateLimiter = rateLimiter;
        this.sanctionQueryPort = sanctionQueryPort;
        this.conversationService = conversationService;
        this.props = props;
        this.demandQueryPort = demandQueryPort;
        this.capabilityService = capabilityService;
        this.cardMessagePort = cardMessagePort;
    }


    // ---------- 确认 / 拒绝 / 撤回（05 §3.3：双方确认同一修订后锁定） ----------

    /**
     * 确认约定（买家或卖家）：对当前修订号的确认；双方确认同一修订且商品仍可交易时，
     * 同事务锁定（商品占用 + 进入待交接）。读取卡片不代表同意约定。
     */
    @Transactional
    public void accept(long actorId, long orderId, Integer revision) {
        // 超时检查+取消在独立事务提交，避免抛业务错误时同事务回滚掉取消
        TradeOrder pre = self().expireResponseIfTimeout(orderId);
        // 仅“超时被自动取消”才是过期错误；已接受/已拒绝等属状态冲突
        boolean expired = pre.getStage() == OrderStage.CANCELLED
                && Instant.now().isAfter(pre.getResponseDeadlineAt());
        TradeOrder order = requireTrader(orderId, actorId, true);
        if (order.getStage() != OrderStage.PENDING_RESPONSE) {
            // 幂等：已锁定且本人已确认当前修订（如网络重试）→ 直接成功
            if (order.getStage() == OrderStage.AWAITING_HANDOVER
                    && revision != null && revision == order.getAgreementRevision()
                    && meConfirmed(order, actorId)) {
                return;
            }
            if (expired) {
                throw new BizException(ErrorCode.ORDER_RESPONSE_EXPIRED, "约定响应已超时，已自动取消");
            }
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "约定已锁定或已结束");
        }
        if (revision == null || revision != order.getAgreementRevision()) {
            throw new BizException(ErrorCode.QUOTE_CHANGED, "约定已更新，请按最新内容确认");
        }
        capabilityService.requireCanPerform(requireUser(actorId));

        boolean isOwner = order.getOwnerId().equals(actorId);
        // 幂等：本人已确认当前修订（修改会清空双方确认）→ 不重复写事件/卡片
        if ((isOwner ? order.getOwnerConfirmedAt() : order.getBuyerConfirmedAt()) != null) {
            return;
        }
        if (isOwner) {
            order.setOwnerConfirmedAt(Instant.now());
        } else {
            order.setBuyerConfirmedAt(Instant.now());
        }
        boolean locked = order.getOwnerConfirmedAt() != null && order.getBuyerConfirmedAt() != null;
        if (locked) {
            occupyForLock(order);
            order.setStage(OrderStage.AWAITING_HANDOVER);
            order.setAcceptedAt(Instant.now());
        }
        orderRepository.save(order);

        String to = locked ? OrderStage.AWAITING_HANDOVER.name() : OrderStage.PENDING_RESPONSE.name();
        Map<String, Object> details = new LinkedHashMap<>();
        if (order.getSnapshot().get("agreement") instanceof Map<?, ?> a) {
            details.put("agreement", a); // 卡片历史态：事件时刻的约定条件
        }
        details.put("agreementRevision", order.getAgreementRevision());
        if (!locked) {
            details.put("participant", isOwner ? "OWNER" : "BUYER");
        }
        long eventId = recordEvent(order, locked ? "AGREEMENT_LOCKED" : "AGREEMENT_CONFIRMED",
                OrderStage.PENDING_RESPONSE.name(), to, actorId, null, details);
        String body = locked
                ? "「" + titleOf(order) + "」的交易约定已锁定，商品已预约，请按约定时间地点交接。"
                : "「" + titleOf(order) + "」的交易约定已被对方确认，请查看最新内容并确认以锁定。";
        notify(order, otherParty(order, actorId),
                locked ? "AGREEMENT_LOCKED" : "AGREEMENT_CONFIRMED",
                (locked ? "AGREEMENT_LOCKED" : "AGREEMENT_CONFIRMED") + ":" + eventId,
                locked ? "交易约定已锁定" : "交易约定已获确认", body, order.getId());
        sendCard(order, actorId, locked ? "双方已确认，约定锁定" : "已确认", eventId);
    }

    /** 锁商品行并占用（锁顺序：订单行 → 商品行）；同事务，失败不留部分成交数据。 */
    private void occupyForLock(TradeOrder order) {
        Item locked = itemRepository.lockById(order.getItemId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        em.refresh(locked); // 同上下文旧实例强制重读锁后状态
        if (locked.getReviewStatus() != ReviewStatus.APPROVED || locked.getAvailability() != Availability.AVAILABLE) {
            throw locked.getAvailability() == Availability.SOLD
                    ? new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品已售出")
                    : new BizException(ErrorCode.ITEM_OCCUPIED, "商品已被占用");
        }
        if (order.getOrderType() == OrderType.SALE && !Boolean.TRUE.equals(locked.getForSale())
                || order.getOrderType() == OrderType.RENTAL && !Boolean.TRUE.equals(locked.getForRent())) {
            throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品不支持该交易方式");
        }
        ItemOccupancy occ = new ItemOccupancy();
        occ.setItemId(locked.getId());
        occ.setOrderId(order.getId());
        occ.setOccupiedAt(Instant.now());
        try {
            occupancyRepository.saveAndFlush(occ);
        } catch (DataIntegrityViolationException ex) {
            throw new BizException(ErrorCode.ITEM_OCCUPIED, "商品已被占用");
        }
        locked.setAvailability(Availability.OCCUPIED);
        itemRepository.save(locked);
    }

    private static long otherParty(TradeOrder order, long selfId) {
        return order.getBuyerId().equals(selfId) ? order.getOwnerId() : order.getBuyerId();
    }

    /** 本人是否已确认当前修订。 */
    private static boolean meConfirmed(TradeOrder order, long actorId) {
        return order.getOwnerId().equals(actorId)
                ? order.getOwnerConfirmedAt() != null
                : order.getBuyerConfirmedAt() != null;
    }

    /** 写交易卡片消息（同事务；源会话为空的历史订单不写）。 */
    private void sendCard(TradeOrder order, long senderId, String text, long tradeEventId) {
        if (order.getSourceConversationId() != null) {
            cardMessagePort.sendCard(order.getSourceConversationId(), senderId,
                    "【交易约定】" + text, tradeEventId);
        }
    }

    /** 拒绝约定：仅非发起方可拒绝（相对发起人），reason 必填。 */
    @Transactional
    public void reject(long actorId, long orderId, String reason) {
        requireText(reason, "拒绝原因必填");
        TradeOrder order = requireTrader(orderId, actorId, true);
        if (order.getStage() != OrderStage.PENDING_RESPONSE) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "约定已锁定或已结束");
        }
        if (order.getInitiatorId().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "发起方不能拒绝自己发起的约定，可撤回");
        }
        long eventId = cancel(order, OrderStage.PENDING_RESPONSE.name(), OrderStage.CANCELLED.name(),
                reason, actorId, "AGREEMENT_REJECTED", null);
        sendCard(order, actorId, "拒绝了" + TradeAgreementService.kindName(order.getOrderType()) + "约定（" + reason + "）", eventId);
    }

    /** 撤回约定：PENDING_RESPONSE，仅发起方可撤回。 */
    @Transactional
    public void withdraw(long actorId, long orderId) {
        TradeOrder order = requireTrader(orderId, actorId, true);
        if (order.getStage() != OrderStage.PENDING_RESPONSE) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "约定已锁定或已结束");
        }
        if (!order.getInitiatorId().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅发起方可撤回约定");
        }
        long eventId = cancel(order, OrderStage.PENDING_RESPONSE.name(), OrderStage.CANCELLED.name(),
                "发起方撤回", actorId, "AGREEMENT_WITHDRAWN", null);
        sendCard(order, actorId, "撤回了" + TradeAgreementService.kindName(order.getOrderType()) + "约定", eventId);
    }


    // ---------- 查询（05 §3.2） ----------

    private static OrderStage parseStage(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return OrderStage.valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "stage 取值无效");
        }
    }

    /** 订单列表：tab 映射角色视角。 */
    @Transactional(readOnly = true)
    public PageResponse<OrderDto.ListItem> list(long me, String tab, String stage, PageQuery query) {
        boolean asBuyer;
        String orderType = null;
        switch (tab == null ? "" : tab) {
            case "" -> asBuyer = true;
            case "bought" -> asBuyer = true;
            case "sold" -> { asBuyer = false; orderType = OrderType.SALE.name(); }
            case "rented" -> { asBuyer = true; orderType = OrderType.RENTAL.name(); }
            case "rented_out" -> { asBuyer = false; orderType = OrderType.RENTAL.name(); }
            default -> throw new BizException(ErrorCode.VALIDATION_ERROR, "tab 取值应为 bought/sold/rented/rented_out");
        }
        Page<TradeOrder> page = orderRepository.ownerPage(asBuyer, me,
                orderType == null ? null : OrderType.valueOf(orderType),
                parseStage(stage), query.toPageable());
        List<OrderDto.ListItem> items = new ArrayList<>();
        for (TradeOrder o : page.getContent()) {
            long counterpartyId = o.getBuyerId().equals(me) ? o.getOwnerId() : o.getBuyerId();
            AppUser cp = userRepository.findById(counterpartyId).orElse(null);
            items.add(new OrderDto.ListItem(
                    String.valueOf(o.getId()), o.getOrderNo(), o.getOrderType().name(),
                    o.getStage().name(), o.getDisputeFlag(),
                    String.valueOf(o.getItemId()), titleOf(o),
                    firstImage(o.getSnapshot()),
                    new OrderDto.UserBrief(counterpartyId, cp == null ? "?" : cp.getNickname()),
                    totalCents(o), o.getCreatedAt(), o.getUpdatedAt(), o.getResponseDeadlineAt()));
        }
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** 订单详情：仅参与者与后台。 */
    @Transactional(readOnly = true)
    public OrderDto.DetailResponse detail(long viewerId, long orderId, boolean backend) {
        TradeOrder o = orderRepository.findById(orderId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
        if (!backend && !o.isParticipant(viewerId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        AppUser buyer = userRepository.findById(o.getBuyerId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        AppUser owner = userRepository.findById(o.getOwnerId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        Map<String, Object> snap = o.getSnapshot();
        @SuppressWarnings("unchecked")
        Map<String, Object> snapItem = (Map<String, Object>) snap.get("item");

        List<OrderDto.ChangeItem> changeItems = new ArrayList<>();
        for (com.educycle.trade.domain.OrderChange c
                : orderChangeRows(orderId)) {
            changeItems.add(new OrderDto.ChangeItem(String.valueOf(c.getId()), c.getChangeType().name(),
                    c.getStatus().name(), proposedByName(c.getProposedBy()), String.valueOf(c.getProposedBy()),
                    c.getProposal() == null ? Map.of() : c.getProposal(),
                    c.getResponseNote(), c.getCreatedAt()));
        }

        List<OrderDto.EventItem> timeline = new ArrayList<>();
        for (OrderEvent e : eventRepository.findLatest(orderId, org.springframework.data.domain.PageRequest.of(0, 50))) {
            timeline.add(new OrderDto.EventItem(e.getEventType(), e.getCreatedAt(),
                    e.getActorId() == null ? null : String.valueOf(e.getActorId())));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> agreementSnap = snap.get("agreement") instanceof Map<?, ?> m
                ? (Map<String, Object>) m : Map.of();
        OrderDto.Agreement agreement = new OrderDto.Agreement(
                o.getAgreementRevision(),
                o.getOwnerConfirmedAt() != null, o.getBuyerConfirmedAt() != null,
                o.getStage() != OrderStage.PENDING_RESPONSE,
                asLong(agreementSnap.get("listPriceCents"), null),
                o.getUnitPriceCents(),
                o.getBaseRentCents(),
                o.getDepositCents(),
                asLong(agreementSnap.get("dueAtHandoverCents"),
                        o.getUnitPriceCents() != null ? o.getUnitPriceCents()
                                : nz(o.getBaseRentCents()) + nz(o.getDepositCents())),
                asLong(agreementSnap.get("dueAtReturnCents"), 0L),
                agreementSnap.get("note") instanceof String s2 ? s2 : "");

        return new OrderDto.DetailResponse(
                String.valueOf(o.getId()), o.getOrderNo(), o.getOrderType().name(),
                o.getStage().name(), o.getDisputeFlag(), o.getSourceDemandId(),
                o.getSourceDemandId() == null ? null
                        : demandQueryPort.findDemand(o.getSourceDemandId())
                        .map(d -> new OrderDto.SourceDemandRef(d.id(), d.title(), d.status()))
                        .orElse(null),
                o.getSourceConversationId(),
                conversationService.findOrderConversationId(o.getId()).orElse(null),
                o.getResponseDeadlineAt(),
                new OrderDto.DetailItem(String.valueOf(o.getItemId()),
                        (String) snapItem.get("title"), firstImageOf(snap), categoryNameOf(snap)),
                new OrderDto.UserBrief(buyer.getId(), buyer.getNickname()),
                new OrderDto.UserBrief(owner.getId(), owner.getNickname()),
                o.getInitiatorId(), o.initiatedBy(),
                new OrderDto.Amounts(o.getUnitPriceCents(), o.getRentDays(), o.getBaseRentCents(),
                        o.getDepositCents(), totalCents(o)),
                new OrderDto.Schedule(o.getStartDate(), effectiveReturnDate(o),
                        o.getMeetingPlaceId(), placeDisplay(o.getMeetingPlaceId(), o.getMeetingPlaceText()),
                        o.getMeetingTime(),
                        effectiveReturnPlaceId(o),
                        placeDisplay(effectiveReturnPlaceId(o), effectiveReturnPlaceText(o)), effectiveReturnAt(o)),
                agreement, handoverItems(o), changeItems, timeline,
                allowedActions(o, viewerId, backend));
    }

    // ---------- 内部工具（供 05 其他服务复用） ----------

    /** 响应超时检查+自动取消（独立事务）：已超时则取消并提交，返回订单最新状态。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public TradeOrder expireResponseIfTimeout(long orderId) {
        TradeOrder order = orderRepository.lockById(orderId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
        if (order.getStage() == OrderStage.PENDING_RESPONSE
                && Instant.now().isAfter(order.getResponseDeadlineAt())) {
            long eventId = cancel(order, OrderStage.PENDING_RESPONSE.name(), OrderStage.CANCELLED.name(),
                    "响应超时", null, "RESPONSE_TIMEOUT", null);
            sendCard(order, order.getOwnerId(), "约定已超时，自动取消", eventId);
        }
        return order;
    }

    public TradeOrder requireParticipant(long orderId, long userId, boolean writeLock) {
        TradeOrder order = writeLock
                ? orderRepository.lockById(orderId).orElseThrow(
                        () -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"))
                : orderRepository.findById(orderId)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
        if (!order.isParticipant(userId) && !isBackend(userId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        return order;
    }

    /** 写权限：学生端写接口仅限订单实际参与方（买家/物主）；后台账号不在此放行（后台动作统一走 /api/v1/admin/**）。 */
    public TradeOrder requireTrader(long orderId, long userId, boolean writeLock) {
        TradeOrder order = writeLock
                ? orderRepository.lockById(orderId).orElseThrow(
                        () -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"))
                : orderRepository.findById(orderId)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
        if (!order.isParticipant(userId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        return order;
    }

    public void saveOrder(TradeOrder order) {
        orderRepository.save(order);
    }

    public TradeOrder requireOrder(long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
    }

    public boolean isBackend(long userId) {
        return userRepository.findById(userId)
                .map(u -> u.getRole().isBackend())
                .orElse(false);
    }

    /** 释放占用 + 商品恢复 AVAILABLE（调用方须已持有订单行锁，同事务）。 */
    public void releaseOccupancy(TradeOrder order) {
        releaseOccupancy(order, Availability.AVAILABLE);
    }

    /** 释放占用并置商品为目标状态（取消→AVAILABLE；完成 SALE→SOLD / RENTAL→归还状态）。
     *  仅释放本订单拥有的占用；未占用商品的订单（如待确认租赁约定）取消不改变商品状态。 */
    public void releaseOccupancy(TradeOrder order, Availability target) {
        ItemOccupancy occ = occupancyRepository.findByOrderId(order.getId()).orElse(null);
        if (occ == null) {
            return;
        }
        occ.setReleasedAt(Instant.now());
        occupancyRepository.deleteByItemIdAndOrderId(order.getItemId(), order.getId());
        em.flush();
        Item item = itemRepository.findById(order.getItemId()).orElse(null);
        if (item != null && (item.getAvailability() == Availability.OCCUPIED
                || item.getAvailability() == Availability.RENTING_OUT)) {
            item.setAvailability(target);
            itemRepository.save(item);
        }
    }

    /** 取消订单（释放占用 + 事件 + 通知），stage 条件由调用方保证；返回事件 ID。 */
    public long cancel(TradeOrder order, String fromStage, String toStage,
                       String reason, Long cancelledBy, String eventType, Map<String, Object> details) {
        order.setStage(OrderStage.valueOf(toStage));
        order.setCancelledAt(Instant.now());
        order.setCancelReason(reason);
        order.setCancelledBy(cancelledBy);
        orderRepository.save(order);
        releaseOccupancy(order);
        long eventId = recordEvent(order, eventType, fromStage, toStage, cancelledBy, reason, details);
        String body = "「" + titleOf(order) + "」的订单已取消" + (reason == null ? "" : "（" + reason + "）");
        notify(order, order.getBuyerId(), "ORDER_CANCELLED", "ORDER_CANCELLED:" + eventId, "订单已取消", body, order.getId());
        notify(order, order.getOwnerId(), "ORDER_CANCELLED_OWNER", "ORDER_CANCELLED_OWNER:" + eventId, "订单已取消", body, order.getId());
        return eventId;
    }

    public long recordEvent(TradeOrder order, String eventType, String fromStage, String toStage,
                            Long actorId, String reason, Map<String, Object> details) {
        OrderEvent e = new OrderEvent();
        e.setOrderId(order.getId());
        e.setEventType(eventType);
        e.setFromStage(fromStage);
        e.setToStage(toStage);
        e.setActorId(actorId);
        e.setReason(reason);
        if (details != null) {
            e.setDetails(details);
        }
        return eventRepository.saveAndFlush(e).getId();
    }

    public void notify(TradeOrder order, long userId, String type, String eventKey,
                       String title, String body, Long refId) {
        notifier.notify(new NotificationEvent(userId, type, eventKey, title, body, "ORDER", refId));
    }

    /** 下单快照（05 §1）。 */
    public Map<String, Object> buildSnapshot(Item item, OrderType type) {
        AppUser owner = userRepository.findById(item.getOwnerId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "物主不存在"));
        Category category = categoryRepository.findById(item.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        Map<String, Object> itemSnap = new LinkedHashMap<>();
        itemSnap.put("id", String.valueOf(item.getId()));
        itemSnap.put("title", item.getTitle());
        itemSnap.put("images", itemImageIds(item.getId()).stream().map(String::valueOf).toList());
        itemSnap.put("description", item.getDescription());
        itemSnap.put("conditionGrade", item.getConditionGrade().name());
        itemSnap.put("flaws", item.getFlaws());
        itemSnap.put("accessories", item.getAccessories());
        itemSnap.put("category", Map.of("code", category.getCode(), "name", category.getName()));
        itemSnap.put("attrs", new HashMap<>(item.getAttrs()));
        itemSnap.put("forSale", item.getForSale());
        itemSnap.put("salePriceCents", item.getSalePriceCents());
        itemSnap.put("forRent", item.getForRent());
        itemSnap.put("dailyRentCents", item.getDailyRentCents());
        itemSnap.put("depositCents", item.getDepositCents());
        itemSnap.put("minRentDays", item.getMinRentDays());
        itemSnap.put("maxRentDays", item.getMaxRentDays());
        itemSnap.put("serviceFeeCents", item.getServiceFeeCents());
        itemSnap.put("serviceFeeNote", item.getServiceFeeNote());

        Map<String, Object> ownerSnap = new LinkedHashMap<>();
        ownerSnap.put("id", String.valueOf(owner.getId()));
        ownerSnap.put("nickname", owner.getNickname());
        ownerSnap.put("avatarFileId", owner.getAvatarFileId() == null ? null : String.valueOf(owner.getAvatarFileId()));

        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("item", itemSnap);
        snap.put("owner", ownerSnap);
        snap.put("notice", currentNotice());
        return snap;
    }

    public Map<String, Object> currentNotice() {
        return noticeRepository.findFirstByIsCurrentTrue()
                .map(n -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("title", n.getTitle());
                    m.put("content", n.getContent());
                    m.put("publishedAt", n.getPublishedAt() == null ? null : n.getPublishedAt().toString());
                    return m;
                })
                .orElseGet(LinkedHashMap::new);
    }

    public List<Long> itemImageIds(long itemId) {
        return attachmentRepository.findFileIdsByBusinessTypeAndBusinessIdIn("item_image", List.of(itemId)).stream()
                .map(r -> (Long) r[1])
                .toList();
    }

    // ---------- 小工具 ----------

    public AppUser requireUser(long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
    }

    public static OrderType parseOrderType(String s) {
        try {
            return OrderType.valueOf(s == null ? "" : s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "orderType 取值应为 SALE 或 RENTAL");
        }
    }

    static long asLong(Object v, Long fallback) {
        Long parsed = asLongOrNull(v);
        return parsed == null ? (fallback == null ? 0L : fallback) : parsed;
    }

    static Long asLongOrNull(Object v) {
        if (v instanceof Number n) {
            return n.longValue();
        }
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /** 租期校验（交易约定共用口径）：起租不早于今天、1–30 天、满足商品租期范围；返回应还日期。 */
    public LocalDate validateRentalPeriod(Item item, LocalDate startDate, int rentDays) {
        if (startDate == null || startDate.isBefore(LocalDate.now(ZONE))) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "开始日期不能早于今天");
        }
        if (rentDays < 1 || rentDays > 30) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "租期须在 1–30 天");
        }
        if (item.getMinRentDays() != null && rentDays < item.getMinRentDays()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "不满足最短租期 " + item.getMinRentDays() + " 天");
        }
        if (item.getMaxRentDays() != null && rentDays > item.getMaxRentDays()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "超过最长租期 " + item.getMaxRentDays() + " 天");
        }
        return startDate.plusDays(rentDays);
    }

    public void requireMeetingPlace(Long placeId) {
        if (placeId == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "需选择面交点");
        }
        MeetingPlace place = meetingPlaceRepository.findById(placeId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "面交点不存在"));
        if (!Boolean.TRUE.equals(place.getActive())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "面交点已停用");
        }
    }

    private static java.time.Instant effectiveReturnAt(TradeOrder o) {
        return o.getEffectiveReturnAt() != null ? o.getEffectiveReturnAt() : o.getReturnMeetingTime();
    }

    /** 归还变更确认后的地点（id 与文本成对生效，避免回退到旧面交点）。 */
    private static Long effectiveReturnPlaceId(TradeOrder o) {
        if (o.getEffectiveReturnPlaceId() != null) {
            return o.getEffectiveReturnPlaceId();
        }
        if (o.getEffectiveReturnPlaceText() != null) {
            return null;
        }
        return o.getReturnMeetingPlaceId();
    }

    private static String effectiveReturnPlaceText(TradeOrder o) {
        if (o.getEffectiveReturnPlaceText() != null) {
            return o.getEffectiveReturnPlaceText();
        }
        if (o.getEffectiveReturnPlaceId() != null) {
            return null;
        }
        return o.getReturnMeetingPlaceText();
    }

    private static java.time.LocalDate effectiveReturnDate(TradeOrder o) {
        java.time.Instant at = effectiveReturnAt(o);
        return at != null ? at.atZone(ZONE).toLocalDate() : o.getReturnDueDate();
    }

    public String placeName(Long placeId) {
        if (placeId == null) {
            return null;
        }
        return meetingPlaceRepository.findById(placeId).map(MeetingPlace::getName).orElse(null);
    }

    /** 面交地点引用：平台面交点 id 或学生自定义文本，二者互斥。 */
    public record PlaceRef(Long id, String text) {
    }

    /** 校验并归一化面交地点：平台面交点优先，其次自定义文本（1–40 字）。 */
    public PlaceRef resolvePlace(Long placeId, String placeText) {
        return resolvePlace(placeId, placeText, "面交地点");
    }

    /** 同上，可指定字段名用于错误提示（如「归还地点」）。 */
    public PlaceRef resolvePlace(Long placeId, String placeText, String label) {
        if (placeId != null) {
            requireMeetingPlace(placeId);
            return new PlaceRef(placeId, null);
        }
        String text = placeText == null ? "" : placeText.trim();
        if (text.isEmpty()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "请填写或选择" + label);
        }
        if (text.length() > 40) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, label + "不超过 40 字");
        }
        return new PlaceRef(null, text);
    }

    /** 面交地点展示：自定义文本优先，其次平台面交点名称。 */
    public String placeDisplay(Long placeId, String placeText) {
        if (placeText != null && !placeText.isBlank()) {
            return placeText;
        }
        return placeName(placeId);
    }

    static String generateOrderNo() {
        return "OD" + ORDER_NO_TS.format(Instant.now().atZone(ZONE))
                + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
    }

    private static long nz(Long v) {
        return v == null ? 0L : v;
    }

    public String titleOf(TradeOrder o) {
        Object t = o.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
        return t == null ? "订单" : t.toString();
    }

    /** 订单总额（面交处理金额：SALE=最终价；RENTAL=总租金+押金），线下处理，平台不经手。 */
    public long totalCents(TradeOrder o) {
        if (o.getOrderType() == OrderType.SALE) {
            return o.getUnitPriceCents() == null ? 0L : o.getUnitPriceCents();
        }
        return (o.getBaseRentCents() == null ? 0 : o.getBaseRentCents()) + o.getDepositCents();
    }

    private List<com.educycle.trade.domain.OrderChange> orderChangeRows(long orderId) {
        return changeRepository.findByOrderIdDesc(orderId, org.springframework.data.domain.PageRequest.of(0, 50));
    }

    private List<OrderDto.HandoverItem> handoverItems(TradeOrder o) {
        List<OrderDto.HandoverItem> items = new ArrayList<>();
        for (com.educycle.trade.domain.HandoverRecord h : handoverRepository.findLatestPerKind(o.getId())) {
            items.add(new OrderDto.HandoverItem(h.getKind().name(), h.getRevision(), h.getStatus().name(),
                    String.valueOf(h.getSubmittedBy()), h.getItemState(), h.getSettlementSummary(), h.getCreatedAt()));
        }
        return items;
    }

    /** 允许动作（05 §3.2）：按“是否约定发起人”给出；与约定卡片动作一致。 */
    public List<String> allowedActions(TradeOrder o, long viewerId, boolean backend) {
        if (backend || o.getStage().terminal() || !o.isParticipant(viewerId)) {
            return List.of();
        }
        boolean isOwner = o.getOwnerId().equals(viewerId);
        boolean isInitiator = o.getInitiatorId().equals(viewerId);
        boolean hasPendingChange = changeRepository
                .findFirstByOrderIdAndStatus(o.getId(), com.educycle.trade.domain.ChangeStatus.PENDING)
                .isPresent();
        return switch (o.getStage()) {
            case PENDING_RESPONSE -> {
                // 已确认当前修订（修改会清空）→ 不再重复确认
                boolean meConfirmed = isOwner ? o.getOwnerConfirmedAt() != null : o.getBuyerConfirmedAt() != null;
                if (isInitiator) {
                    // 发起方提交条款时已自动确认；对方修改使其失效时仍可补确认
                    List<String> actions = new ArrayList<>();
                    if (!meConfirmed) {
                        actions.add("confirm");
                    }
                    actions.add("withdraw");
                    actions.add("edit");
                    yield List.copyOf(actions);
                }
                yield meConfirmed ? List.of("edit") : List.of("confirm", "edit", "reject");
            }
            case AWAITING_HANDOVER -> {
                List<String> actions = new ArrayList<>();
                if (isOwner && !hasPendingChange) {
                    actions.add("submitHandover");
                }
                if (!hasPendingChange) {
                    actions.add("proposeCancel");
                }
                yield List.copyOf(actions);
            }
            case RENTING -> {
                List<String> actions = new ArrayList<>();
                if (isOwner && !hasPendingChange) {
                    actions.add("submitHandover");
                }
                if (!hasPendingChange) {
                    actions.add("requestReturnChange");
                    actions.add("proposeCancel");
                }
                yield List.copyOf(actions);
            }
            case AWAITING_RETURN -> hasPendingChange ? List.of() : List.of("proposeCancel");
            default -> List.of();
        };
    }

    private String firstImage(Map<String, Object> snap) {
        if (snap.get("item") instanceof Map<?, ?> m && m.get("images") instanceof List<?> imgs && !imgs.isEmpty()) {
            return String.valueOf(imgs.get(0));
        }
        return null;
    }

    private String firstImageOf(Map<String, Object> snap) {
        return firstImage(snap);
    }

    private String categoryNameOf(Map<String, Object> snap) {
        if (snap.get("item") instanceof Map<?, ?> m && m.get("category") instanceof Map<?, ?> c) {
            return String.valueOf(c.get("name"));
        }
        return null;
    }

    private String proposedByName(Long userId) {
        return userRepository.findById(userId).map(AppUser::getNickname).orElse("?");
    }

    private static void requireText(String s, String msg) {
        if (s == null || s.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, msg);
        }
    }
}
