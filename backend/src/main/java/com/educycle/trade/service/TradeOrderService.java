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
import com.educycle.trade.domain.DueContext;
import com.educycle.trade.domain.FundRecord;
import com.educycle.trade.domain.FundType;
import com.educycle.trade.domain.ItemOccupancy;
import com.educycle.trade.domain.OrderEvent;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.SettlementMethod;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.dto.OrderDto;
import com.educycle.trade.repository.FundConfirmationRepository;
import com.educycle.trade.repository.FundRecordRepository;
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
 * 订单核心（05 §3.1–3.3）：试算、创建（占用+款项+会话）、列表、详情、接受/拒绝/撤回。
 * 并发规则（05 §4.1）：先订单行锁、后商品行锁。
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
    private final FundRecordRepository fundRepository;
    private final FundConfirmationRepository fundConfirmationRepository;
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

    @PersistenceContext
    private EntityManager em;

    public TradeOrderService(TradeOrderRepository orderRepository,
                             ItemOccupancyRepository occupancyRepository,
                             OrderEventRepository eventRepository,
                             FundRecordRepository fundRepository,
                             FundConfirmationRepository fundConfirmationRepository,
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
                             DemandQueryPort demandQueryPort) {
        this.orderRepository = orderRepository;
        this.occupancyRepository = occupancyRepository;
        this.eventRepository = eventRepository;
        this.fundRepository = fundRepository;
        this.fundConfirmationRepository = fundConfirmationRepository;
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
    }

    // ---------- 试算（05 §3.1） ----------

    /** 金额试算：只处理 SALE，服务端按商品售价计算，不落库；RENTAL 须经商品会话协商。 */
    @Transactional(readOnly = true)
    public OrderDto.QuoteResponse quote(long userId, OrderDto.QuoteRequest req) {
        Item item = itemRepository.findById(req.itemId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        if (item.getReviewStatus() != ReviewStatus.APPROVED) {
            throw new BizException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        if (item.getAvailability() == Availability.SOLD) {
            throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品已售出");
        }
        if (item.getAvailability() != Availability.AVAILABLE) {
            throw new BizException(ErrorCode.ITEM_OCCUPIED, "商品已被占用");
        }
        OrderType type = parseOrderType(req.orderType());
        if (type == OrderType.RENTAL) {
            throw new BizException(ErrorCode.RENTAL_NEGOTIATION_REQUIRED,
                    "租赁须在商品会话中协商并提交租赁约定，不支持直接下单");
        }
        if (!Boolean.TRUE.equals(item.getForSale())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "商品不支持出售");
        }
        requireMeetingPlace(req.meetingPlaceId());

        // SALE：货款即售价，无押金与服务费（服务费随租赁约定）
        long unitPrice = item.getSalePriceCents();
        List<OrderDto.FeeItem> fees = List.of();
        long dueAtHandover = unitPrice;
        long dueAtReturn = 0L;

        AppUser owner = userRepository.findById(item.getOwnerId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "物主不存在"));
        Category category = categoryRepository.findById(item.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        return new OrderDto.QuoteResponse(
                unitPrice, null, null, 0L, fees, dueAtHandover, dueAtReturn, null,
                new OrderDto.ItemBrief(item.getId(), item.getTitle(), itemImageIds(item.getId()),
                        item.getConditionGrade().name(), item.getFlaws()),
                new OrderDto.OwnerBrief(owner.getId(), owner.getNickname()),
                currentNotice());
    }

    // ---------- 创建（05 §3.1） ----------

    /** 创建订单：只处理 SALE；试算比对 → 订单行（幂等）→ 锁商品 → 占用 → 款项 → 会话 → 事件+通知。 */
    @Transactional
    public OrderDto.CreateResponse create(long buyerId, OrderDto.CreateRequest req) {
        AppUser buyer = requireUser(buyerId);
        OrderType type = parseOrderType(req.orderType());
        if (type == OrderType.RENTAL) {
            throw new BizException(ErrorCode.RENTAL_NEGOTIATION_REQUIRED,
                    "租赁须在商品会话中协商并提交租赁约定，不支持直接下单");
        }
        long expHandover = nz(req.expectedTotals() == null ? null : req.expectedTotals().dueAtHandoverCents());
        long expReturn = nz(req.expectedTotals() == null ? null : req.expectedTotals().dueAtReturnCents());
        long expDeposit = nz(req.expectedTotals() == null ? null : req.expectedTotals().depositCents());

        // 幂等前置：同 key 直接返回/报错，不消耗限流与配额
        Optional<TradeOrder> existing =
                orderRepository.findByBuyerIdAndIdempotencyKey(buyerId, req.idempotencyKey());
        if (existing.isPresent()) {
            TradeOrder e = existing.get();
            long storedHandover = type == OrderType.SALE
                    ? e.getUnitPriceCents()
                    : nz(e.getBaseRentCents()) + nz(e.getDepositCents());
            boolean same = e.getItemId().equals(req.itemId())
                    && e.getOrderType() == type
                    && java.util.Objects.equals(e.getRentDays(), req.rentDays())
                    && java.util.Objects.equals(e.getStartDate(), req.startDate())
                    && java.util.Objects.equals(e.getMeetingPlaceId(), req.meetingPlaceId())
                    && expHandover == storedHandover
                    && expDeposit == nz(e.getDepositCents());
            if (same) {
                return toCreateResponse(e, false);
            }
            throw new BizException(ErrorCode.DUPLICATE_CLIENT_KEY, "幂等键已用于不同内容的订单");
        }

        rateLimiter.check(RateLimitScenario.ORDER_CREATE, String.valueOf(buyerId));
        requireCanCreateOrder(buyer);
        OrderDto.QuoteResponse q = quote(buyerId, new OrderDto.QuoteRequest(
                req.itemId(), req.orderType(), req.startDate(), req.rentDays(),
                req.meetingPlaceId(), req.meetingTime()));
        if (expHandover != q.dueAtHandoverCents() || expReturn != q.dueAtReturnCents()
                || expDeposit != q.depositCents()) {
            throw new BizException(ErrorCode.QUOTE_CHANGED, "金额已变化，请重新确认试算结果");
        }
        Item item = itemRepository.findById(req.itemId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        if (item.getOwnerId().equals(buyerId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "不能对自己发布的商品下单");
        }
        if (orderRepository.countByBuyerIdAndStage(buyerId, OrderStage.PENDING_RESPONSE)
                >= props.getTrade().getMaxPendingOrders()) {
            throw new BizException(ErrorCode.PENDING_ORDER_LIMIT, "待响应订单已达上限");
        }

        // 来源求租需求（08 §3）：ACTIVE、未过期且属于当前用户
        if (req.sourceDemandId() != null) {
            long demandId = req.sourceDemandId();
            if (!demandQueryPort.isOrderableDemand(demandId, buyerId)) {
                throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "求租需求不可用");
            }
        }

        // 1. 先插入订单行（幂等键 + 行锁）
        TradeOrder order = new TradeOrder();
        order.setOrderNo(generateOrderNo());
        order.setBuyerId(buyerId);
        order.setOwnerId(item.getOwnerId());
        order.setItemId(item.getId());
        order.setSourceDemandId(req.sourceDemandId());
        order.setOrderType(type);
        order.setStage(OrderStage.PENDING_RESPONSE);
        order.setUnitPriceCents(q.unitPriceCents());
        order.setDepositCents(0L);
        order.setMeetingPlaceId(req.meetingPlaceId());
        order.setMeetingTime(req.meetingTime());
        order.setSnapshot(buildSnapshot(item, type));
        order.setIdempotencyKey(req.idempotencyKey());
        order.setResponseDeadlineAt(Instant.now().plus(props.getTrade().getResponseTimeout()));
        try {
            order = orderRepository.saveAndFlush(order);
        } catch (DataIntegrityViolationException ex) {
            // 并发同 key：返回原订单；其余冲突上抛
            Optional<TradeOrder> concurrent =
                    orderRepository.findByBuyerIdAndIdempotencyKey(buyerId, req.idempotencyKey());
            return concurrent.map(o -> toCreateResponse(o, false)).orElseThrow(() -> ex);
        }

        // 2. 锁商品行重查（锁顺序：订单行 → 商品行）
        Item locked = itemRepository.lockById(item.getId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        em.refresh(locked); // 同上下文旧实例强制重读锁后状态
        if (locked.getReviewStatus() != ReviewStatus.APPROVED || locked.getAvailability() != Availability.AVAILABLE) {
            throw locked.getAvailability() == Availability.SOLD
                    ? new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品已售出")
                    : new BizException(ErrorCode.ITEM_OCCUPIED, "商品已被占用");
        }
        if (type == OrderType.SALE && !Boolean.TRUE.equals(locked.getForSale())
                || type == OrderType.RENTAL && !Boolean.TRUE.equals(locked.getForRent())) {
            throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品不支持该交易方式");
        }

        // 3. 占用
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

        // 4. 按快照生成约定款项
        createBaseFunds(order, q, item);

        // 5. 创建订单会话（04）
        conversationService.getOrCreate(buyerId, new ConversationDto.CreateRequest("ORDER", null, order.getId()));

        // 6. 事件 + 通知物主
        long eventId = recordEvent(order, "ORDER_CREATED", null, OrderStage.PENDING_RESPONSE.name(),
                buyerId, null, null);
        notifier.notify(new NotificationEvent(order.getOwnerId(), "ORDER_CREATED",
                "ORDER_CREATED:" + eventId, "新订单请求",
                "「" + item.getTitle() + "」收到" + (type == OrderType.SALE ? "购买" : "租用")
                        + "请求，请在 " + toMinutes(props.getTrade().getResponseTimeout()) + " 分钟内处理。",
                "ORDER", order.getId()));
        return toCreateResponse(order, true);
    }

    // ---------- 接受 / 拒绝 / 撤回（05 §3.3） ----------

    /** 物主接受：PENDING_RESPONSE 且未过期；过期则同事务自动取消并返回过期错误。 */
    @Transactional
    public void accept(long actorId, long orderId) {
        // 超时检查+取消在独立事务提交，避免抛业务错误时同事务回滚掉取消
        TradeOrder pre = self().expireResponseIfTimeout(orderId);
        // 仅“超时被自动取消”才是过期错误；已接受/已拒绝等属状态冲突
        boolean expired = pre.getStage() == OrderStage.CANCELLED
                && Instant.now().isAfter(pre.getResponseDeadlineAt());
        TradeOrder order = requireTrader(orderId, actorId, true);
        if (order.getStage() != OrderStage.PENDING_RESPONSE) {
            if (expired) {
                throw new BizException(ErrorCode.ORDER_RESPONSE_EXPIRED, "订单响应已超时，已自动取消");
            }
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单不在待响应状态");
        }
        if (!order.getOwnerId().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅物主可接受订单");
        }
        if (order.getOrderType() == OrderType.RENTAL) {
            confirmRentalAgreement(order);
        } else {
            order.setStage(OrderStage.AWAITING_HANDOVER);
            order.setAcceptedAt(Instant.now());
            orderRepository.save(order);
        }
        long eventId = recordEvent(order, "ORDER_ACCEPTED", OrderStage.PENDING_RESPONSE.name(),
                OrderStage.AWAITING_HANDOVER.name(), actorId, null, null);
        notify(order, order.getBuyerId(), "ORDER_ACCEPTED", "ORDER_ACCEPTED:" + eventId,
                order.getOrderType() == OrderType.RENTAL ? "租赁约定已确认" : "订单已被接受",
                "「" + titleOf(order) + "」" + (order.getOrderType() == OrderType.RENTAL
                        ? "的租赁约定已确认，商品已预约，请按约定时间地点交接"
                        : "的订单已被接受，请按约定时间地点交接"),
                eventId);
    }

    /**
     * 确认租赁约定：锁商品行（锁顺序：订单行 → 商品行），写占用、按约定生成款项、进入待交接、建立订单会话；
     * 同事务，失败不留部分成交数据。重复确认由阶段检查与占用唯一约束兜底。
     */
    private void confirmRentalAgreement(TradeOrder order) {
        Item locked = itemRepository.lockById(order.getItemId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        em.refresh(locked); // 同上下文旧实例强制重读锁后状态
        if (locked.getReviewStatus() != ReviewStatus.APPROVED || locked.getAvailability() != Availability.AVAILABLE) {
            throw locked.getAvailability() == Availability.SOLD
                    ? new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品已售出")
                    : new BizException(ErrorCode.ITEM_OCCUPIED, "商品已被占用");
        }
        if (!Boolean.TRUE.equals(locked.getForRent())) {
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

        createAgreementFunds(order);

        order.setStage(OrderStage.AWAITING_HANDOVER);
        order.setAcceptedAt(Instant.now());
        orderRepository.save(order);

        conversationService.getOrCreate(order.getBuyerId(),
                new ConversationDto.CreateRequest("ORDER", null, order.getId()));
    }

    /** 按提交时保存的约定金额生成款项（不按商品参考价重算）。 */
    @SuppressWarnings("unchecked")
    void createAgreementFunds(TradeOrder order) {
        Map<String, Object> agreement =
                order.getSnapshot().get("agreement") instanceof Map<?, ?> a ? (Map<String, Object>) a : Map.of();
        long baseRent = asLong(agreement.get("baseRentCents"), order.getBaseRentCents());
        long deposit = asLong(agreement.get("depositCents"), order.getDepositCents());
        saveFund(order.getId(), FundType.RENT, order.getBuyerId(), order.getOwnerId(),
                baseRent, SettlementMethod.OFFLINE, DueContext.AT_HANDOVER, "租金（约定总额）");
        if (deposit > 0) {
            saveFund(order.getId(), FundType.DEPOSIT, order.getBuyerId(), order.getOwnerId(),
                    deposit, SettlementMethod.OFFLINE, DueContext.AT_HANDOVER, "押金（约定）");
        }
        long serviceFee = asLong(agreement.get("serviceFeeCents"), null);
        Long serviceUid = agreement.get("serviceUid") instanceof Number n ? n.longValue() : null;
        if (serviceFee > 0 && serviceUid != null) {
            String note = agreement.get("serviceFeeNote") instanceof String s && !s.isBlank() ? s : "服务费";
            saveFund(order.getId(), FundType.SERVICE_FEE, order.getBuyerId(), serviceUid,
                    serviceFee, SettlementMethod.OFFLINE, DueContext.AT_RETURN, note);
        }
    }

    static long asLong(Object v, Long fallback) {
        if (v instanceof Number n) {
            return n.longValue();
        }
        return fallback == null ? 0L : fallback;
    }

    /** 租期校验（租赁约定与出售共用口径）：起租不早于今天、1–30 天、满足商品租期范围；返回应还日期。 */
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

    /** 物主拒绝：reason 必填。 */
    @Transactional
    public void reject(long actorId, long orderId, String reason) {
        requireText(reason, "拒绝原因必填");
        TradeOrder order = requireTrader(orderId, actorId, true);
        if (order.getStage() != OrderStage.PENDING_RESPONSE) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单不在待响应状态");
        }
        if (!order.getOwnerId().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅物主可拒绝订单");
        }
        cancel(order, OrderStage.PENDING_RESPONSE.name(), OrderStage.CANCELLED.name(),
                reason, actorId, "ORDER_REJECTED", null);
        notify(order, order.getBuyerId(), "ORDER_REJECTED", "ORDER_REJECTED:" + order.getId(),
                "订单被拒绝", "「" + titleOf(order) + "」的订单被拒绝，原因：" + reason, order.getId());
    }

    /** 发起方撤回。 */
    @Transactional
    public void withdraw(long actorId, long orderId) {
        TradeOrder order = requireTrader(orderId, actorId, true);
        if (order.getStage() != OrderStage.PENDING_RESPONSE) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单不在待响应状态");
        }
        if (!order.getBuyerId().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅发起方可撤回");
        }
        cancel(order, OrderStage.PENDING_RESPONSE.name(), OrderStage.CANCELLED.name(),
                "发起方撤回", actorId, "ORDER_WITHDRAWN", null);
        notify(order, order.getOwnerId(), "ORDER_WITHDRAWN", "ORDER_WITHDRAWN:" + order.getId(),
                "订单已撤回", "「" + titleOf(order) + "」的订单已被发起方撤回。", order.getId());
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
        @SuppressWarnings("unchecked")
        Map<String, Object> snapOwner = (Map<String, Object>) snap.get("owner");
        List<FundRecord> funds = fundRepository.findByOrderIdOrderByCreatedAtAscIdAsc(orderId);
        Map<Long, List<com.educycle.trade.domain.FundConfirmation>> confirms = loadFundConfirmations(funds);

        List<OrderDto.FundItem> fundItems = new ArrayList<>();
        for (FundRecord f : funds) {
            List<com.educycle.trade.domain.FundConfirmation> rows = confirms.getOrDefault(f.getId(), List.of());
            boolean payerDeclared = rows.stream().anyMatch(r -> r.getUserId().equals(f.getPayerId())
                    && r.getState() == com.educycle.trade.domain.FundConfirmState.DECLARED);
            boolean payeeConfirmed = rows.stream().anyMatch(r -> r.getUserId().equals(f.getPayeeId())
                    && r.getState() == com.educycle.trade.domain.FundConfirmState.CONFIRMED);
            fundItems.add(new OrderDto.FundItem(
                    String.valueOf(f.getId()), f.getFundType().name(), f.getAmountCents(),
                    f.getSettlement().name(), f.getDueContext().name(),
                    f.getAgainstFundId() == null ? null : String.valueOf(f.getAgainstFundId()),
                    f.getNote(), f.getDisputed(), payerDeclared, payeeConfirmed));
        }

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

        return new OrderDto.DetailResponse(
                String.valueOf(o.getId()), o.getOrderNo(), o.getOrderType().name(),
                o.getStage().name(), o.getDisputeFlag(), o.getSourceDemandId(),
                o.getSourceConversationId(),
                conversationService.findOrderConversationId(o.getId()).orElse(null),
                o.getResponseDeadlineAt(),
                new OrderDto.DetailItem(String.valueOf(o.getItemId()),
                        (String) snapItem.get("title"), firstImageOf(snap), categoryNameOf(snap)),
                new OrderDto.UserBrief(buyer.getId(), buyer.getNickname()),
                new OrderDto.UserBrief(owner.getId(), owner.getNickname()),
                new OrderDto.Amounts(o.getUnitPriceCents(), o.getRentDays(), o.getBaseRentCents(),
                        o.getDepositCents(), dueFees(funds), totalCents(o)),
                new OrderDto.Schedule(o.getStartDate(), o.getReturnDueDate(),
                        placeName(o.getMeetingPlaceId()), o.getMeetingTime(),
                        placeName(o.getReturnMeetingPlaceId()), o.getReturnMeetingTime()),
                fundItems, handoverItems(o), changeItems, timeline,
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
            cancel(order, OrderStage.PENDING_RESPONSE.name(), OrderStage.CANCELLED.name(),
                    "响应超时", null, "RESPONSE_TIMEOUT", null);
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

    /** 款项访问（05 §3.6）：读允许参与者与后台；写允许订单实际参与方（买家/物主）或本款项收付款人（如平台服务费收款账号），后台角色不整体放行。 */
    public TradeOrder requireFundAccess(long orderId, long userId, boolean writeLock,
                                        long payerId, long payeeId) {
        TradeOrder order = writeLock
                ? orderRepository.lockById(orderId).orElseThrow(
                        () -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"))
                : orderRepository.findById(orderId)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
        if (!order.isParticipant(userId) && userId != payerId && userId != payeeId) {
            if (writeLock || !isBackend(userId)) {
                throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
            }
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

    /** 取消订单（释放占用 + 事件），stage 条件由调用方保证。 */
    public void cancel(TradeOrder order, String fromStage, String toStage,
                       String reason, Long cancelledBy, String eventType, Map<String, Object> details) {
        order.setStage(OrderStage.valueOf(toStage));
        order.setCancelledAt(Instant.now());
        order.setCancelReason(reason);
        order.setCancelledBy(cancelledBy);
        orderRepository.save(order);
        releaseOccupancy(order);
        long eventId = recordEvent(order, eventType, fromStage, toStage, cancelledBy, reason, details);
        notify(order, order.getBuyerId(), "ORDER_CANCELLED", "ORDER_CANCELLED:" + eventId,
                "订单已取消", "「" + titleOf(order) + "」的订单已取消" + (reason == null ? "" : "（" + reason + "）"),
                order.getId());
        notify(order, order.getOwnerId(), "ORDER_CANCELLED_OWNER", "ORDER_CANCELLED_OWNER:" + eventId,
                "订单已取消", "「" + titleOf(order) + "」的订单已取消" + (reason == null ? "" : "（" + reason + "）"),
                order.getId());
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

    public void createBaseFunds(TradeOrder order, OrderDto.QuoteResponse q, Item item) {
        if (order.getOrderType() == OrderType.SALE) {
            saveFund(order.getId(), FundType.SALE_PAYMENT, order.getBuyerId(), order.getOwnerId(),
                    q.unitPriceCents(), SettlementMethod.OFFLINE, DueContext.AT_HANDOVER, "货款");
        } else {
            saveFund(order.getId(), FundType.RENT, order.getBuyerId(), order.getOwnerId(),
                    q.baseRentCents(), SettlementMethod.OFFLINE, DueContext.AT_HANDOVER, "租金");
            if (order.getDepositCents() > 0) {
                saveFund(order.getId(), FundType.DEPOSIT, order.getBuyerId(), order.getOwnerId(),
                        order.getDepositCents(), SettlementMethod.OFFLINE, DueContext.AT_HANDOVER, "押金");
            }
            if (item.getServiceFeeCents() > 0 && props.getPlatform().getServiceUid() != null) {
                saveFund(order.getId(), FundType.SERVICE_FEE, order.getBuyerId(),
                        props.getPlatform().getServiceUid(), item.getServiceFeeCents(),
                        SettlementMethod.OFFLINE, DueContext.AT_RETURN,
                        item.getServiceFeeNote().isEmpty() ? "服务费" : item.getServiceFeeNote());
            }
        }
    }

    public FundRecord saveFund(long orderId, FundType type, Long payerId, Long payeeId,
                               long amountCents, SettlementMethod settlement, DueContext due, String note) {
        FundRecord f = new FundRecord();
        f.setOrderId(orderId);
        f.setFundType(type);
        f.setPayerId(payerId);
        f.setPayeeId(payeeId);
        f.setAmountCents(amountCents);
        f.setSettlement(settlement);
        f.setDueContext(due);
        f.setNote(note == null ? "" : note);
        return fundRepository.save(f);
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

    /** 创建订单能力（06 §3.1）：VERIFIED ∧ 非 SUSPENDED ∧ 无生效 NEW_ORDER_BAN。 */
    public void requireCanCreateOrder(AppUser user) {
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需完成校园身份认证后才能下单");
        }
        if (user.getAccountStatus() == com.educycle.infrastructure.common.AccountStatus.SUSPENDED) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "账号处于暂停状态，暂不能下单");
        }
        boolean ban = sanctionQueryPort.findActive(user.getId()).stream()
                .anyMatch(s -> SanctionCodes.NEW_ORDER_BAN.equals(s.code()));
        if (ban) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "你的账号处于新单限制中，暂不能下单");
        }
    }

    public static OrderType parseOrderType(String s) {
        try {
            return OrderType.valueOf(s == null ? "" : s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "orderType 取值应为 SALE 或 RENTAL");
        }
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

    public String placeName(Long placeId) {
        if (placeId == null) {
            return null;
        }
        return meetingPlaceRepository.findById(placeId).map(MeetingPlace::getName).orElse(null);
    }

    static String generateOrderNo() {
        return "OD" + ORDER_NO_TS.format(Instant.now().atZone(ZONE))
                + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
    }

    private static long nz(Long v) {
        return v == null ? 0L : v;
    }

    private static String toMinutes(java.time.Duration d) {
        return String.valueOf(d.toMinutes());
    }

    private OrderDto.CreateResponse toCreateResponse(TradeOrder o, boolean created) {
        return new OrderDto.CreateResponse(String.valueOf(o.getId()), o.getOrderNo(),
                o.getStage().name(), o.getResponseDeadlineAt(), created);
    }

    private String titleOf(TradeOrder o) {
        Object t = o.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
        return t == null ? "订单" : t.toString();
    }

    /** 订单总额（SALE=单价；RENTAL=租金+押金+服务费）。 */
    public long totalCents(TradeOrder o) {
        if (o.getOrderType() == OrderType.SALE) {
            return o.getUnitPriceCents();
        }
        long fee = fundRepository.findByOrderIdOrderByCreatedAtAscIdAsc(o.getId()).stream()
                .filter(f -> f.getFundType() == FundType.SERVICE_FEE)
                .mapToLong(FundRecord::getAmountCents).sum();
        return (o.getBaseRentCents() == null ? 0 : o.getBaseRentCents())
                + o.getDepositCents() + fee;
    }

    private List<OrderDto.FeeItem> dueFees(List<FundRecord> funds) {
        return funds.stream()
                .filter(f -> f.getFundType() == FundType.SERVICE_FEE)
                .map(f -> new OrderDto.FeeItem(f.getFundType().name(), f.getAmountCents(),
                        f.getNote(), f.getDueContext().name()))
                .toList();
    }

    private Map<Long, List<com.educycle.trade.domain.FundConfirmation>> loadFundConfirmations(List<FundRecord> funds) {
        Map<Long, List<com.educycle.trade.domain.FundConfirmation>> map = new HashMap<>();
        if (funds.isEmpty()) {
            return map;
        }
        List<Long> ids = funds.stream().map(FundRecord::getId).toList();
        for (com.educycle.trade.domain.FundConfirmation c : fundConfirmationRepository.findByFundIdIn(ids)) {
            map.computeIfAbsent(c.getFundId(), k -> new ArrayList<>()).add(c);
        }
        return map;
    }

    private List<com.educycle.trade.domain.OrderChange> orderChangeRows(long orderId) {
        return changeRepository.findByOrderIdDesc(orderId, org.springframework.data.domain.PageRequest.of(0, 50));
    }

    private List<OrderDto.HandoverItem> handoverItems(TradeOrder o) {
        List<OrderDto.HandoverItem> items = new ArrayList<>();
        for (com.educycle.trade.domain.HandoverRecord h : handoverRepository.findLatestPerKind(o.getId())) {
            items.add(new OrderDto.HandoverItem(h.getKind().name(), h.getRevision(), h.getStatus().name(),
                    String.valueOf(h.getSubmittedBy()), h.getItemState(), h.getCreatedAt()));
        }
        return items;
    }

    /** 允许动作（05 §3.2）：按阶段 + 角色推导。 */
    private List<String> allowedActions(TradeOrder o, long viewerId, boolean backend) {
        if (backend || o.getStage().terminal()) {
            return List.of();
        }
        List<String> actions = new ArrayList<>();
        boolean isOwner = o.getOwnerId().equals(viewerId);
        switch (o.getStage()) {
            case PENDING_RESPONSE -> {
                if (isOwner) {
                    actions.add("accept");
                    actions.add("reject");
                } else {
                    actions.add("withdraw");
                }
            }
            case AWAITING_HANDOVER -> {
                actions.add("proposeCancel");
                actions.add("proposeReschedule");
                actions.add("submitHandover");
            }
            case RENTING, AWAITING_RETURN -> {
                actions.add("proposeCancel");
                actions.add("proposeReturnSchedule");
                actions.add("submitHandover");
            }
            case AWAITING_SETTLEMENT -> actions.add("proposeAmountAdjust");
            default -> { }
        }
        List<FundRecord> funds = fundRepository.findByOrderIdOrderByCreatedAtAscIdAsc(o.getId());
        for (FundRecord f : funds) {
            if (f.getPayerId().equals(viewerId) && !f.getDisputed()) {
                actions.add("declareFund");
            }
            if (f.getPayeeId().equals(viewerId) && !f.getDisputed()) {
                actions.add("confirmFund");
            }
            if (!f.getDisputed()) {
                actions.add("disputeFund");
            } else {
                actions.add("resolveFund");
            }
        }
        return actions.stream().distinct().toList();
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
