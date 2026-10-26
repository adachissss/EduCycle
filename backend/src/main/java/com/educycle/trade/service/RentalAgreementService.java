package com.educycle.trade.service;

import com.educycle.account.domain.AppUser;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.common.DemandQueryPort;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.ratelimit.RateLimitScenario;
import com.educycle.infrastructure.ratelimit.RateLimiter;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.messaging.domain.Conversation;
import com.educycle.messaging.repository.ConversationRepository;
import com.educycle.trade.domain.DueContext;
import com.educycle.trade.domain.FundType;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.dto.OrderDto;
import com.educycle.trade.dto.RentalAgreementDto;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 租赁约定（05 §3.5）：商品会话中的试算、提交与记录查询。
 * 约定不占用商品、不生成款项、不建立订单会话；物主经统一订单 accept 确认后成交。
 */
@Service
public class RentalAgreementService {

    private final ConversationRepository conversationRepository;
    private final TradeOrderService orderService;
    private final TradeOrderRepository orderRepository;
    private final ItemRepository itemRepository;
    private final RateLimiter rateLimiter;
    private final EduCycleProperties props;
    private final DemandQueryPort demandQueryPort;

    public RentalAgreementService(ConversationRepository conversationRepository,
                                  TradeOrderService orderService,
                                  TradeOrderRepository orderRepository,
                                  ItemRepository itemRepository,
                                  RateLimiter rateLimiter,
                                  EduCycleProperties props,
                                  DemandQueryPort demandQueryPort) {
        this.conversationRepository = conversationRepository;
        this.orderService = orderService;
        this.orderRepository = orderRepository;
        this.itemRepository = itemRepository;
        this.rateLimiter = rateLimiter;
        this.props = props;
        this.demandQueryPort = demandQueryPort;
    }

    /** 试算：按租客填写的约定条件计算金额，不落库。 */
    @Transactional(readOnly = true)
    public OrderDto.QuoteResponse quote(long me, long conversationId, RentalAgreementDto.QuoteRequest req) {
        Item item = requireTradeableRenterItem(conversationId, me);
        int rentDays = requireDays(req.rentDays());
        LocalDate startDate = requireStart(req.startDate());
        long baseRent = requireRent(req.baseRentCents());
        long deposit = requireDeposit(req.depositCents());
        LocalDate returnDue = orderService.validateRentalPeriod(item, startDate, rentDays);
        orderService.requireMeetingPlace(req.meetingPlaceId());
        requireMeetingTime(req.meetingTime());
        requireNote(req.agreementNote());

        List<OrderDto.FeeItem> fees = new ArrayList<>();
        long serviceFee = item.getServiceFeeCents();
        Long serviceUid = props.getPlatform().getServiceUid();
        if (serviceFee > 0 && serviceUid != null) {
            fees.add(new OrderDto.FeeItem(FundType.SERVICE_FEE.name(), serviceFee,
                    item.getServiceFeeNote(), DueContext.AT_RETURN.name()));
        }
        long dueAtHandover = baseRent + deposit;
        long dueAtReturn = fees.stream().mapToLong(OrderDto.FeeItem::amountCents).sum();

        AppUser owner = orderService.requireUser(item.getOwnerId());
        return new OrderDto.QuoteResponse(
                item.getDailyRentCents(), rentDays, baseRent, deposit, fees,
                dueAtHandover, dueAtReturn, returnDue,
                new OrderDto.ItemBrief(item.getId(), item.getTitle(), orderService.itemImageIds(item.getId()),
                        item.getConditionGrade().name(), item.getFlaws()),
                new OrderDto.OwnerBrief(owner.getId(), owner.getNickname()),
                orderService.currentNotice());
    }

    /** 提交：创建 PENDING_RESPONSE 租赁约定（不占用、不生成款项、不建立订单会话）。 */
    @Transactional
    public OrderDto.CreateResponse submit(long me, long conversationId, RentalAgreementDto.SubmitRequest req) {
        Item item = requireTradeableRenterItem(conversationId, me);
        AppUser buyer = orderService.requireUser(me);
        requireText(req.idempotencyKey(), "idempotencyKey 必填");

        // 幂等前置：同 key 同内容返回原约定，不消耗限流与配额
        Optional<TradeOrder> existing = orderRepository.findByBuyerIdAndIdempotencyKey(me, req.idempotencyKey());
        if (existing.isPresent()) {
            TradeOrder e = existing.get();
            boolean same = e.getOrderType() == OrderType.RENTAL
                    && e.getItemId().equals(item.getId())
                    && Objects.equals(e.getRentDays(), req.rentDays())
                    && Objects.equals(e.getStartDate(), req.startDate())
                    && Objects.equals(e.getMeetingPlaceId(), req.meetingPlaceId())
                    && Objects.equals(e.getMeetingTime(), req.meetingTime())
                    && nz(e.getBaseRentCents()) == nz(req.baseRentCents())
                    && e.getDepositCents() == nz(req.depositCents())
                    && noteEquals(e, req.agreementNote());
            if (same) {
                return toCreateResponse(e, false);
            }
            throw new BizException(ErrorCode.DUPLICATE_CLIENT_KEY, "幂等键已用于不同内容的约定");
        }

        rateLimiter.check(RateLimitScenario.ORDER_CREATE, String.valueOf(me));
        orderService.requireCanCreateOrder(buyer);
        if (orderRepository.countByBuyerIdAndStage(me, OrderStage.PENDING_RESPONSE)
                >= props.getTrade().getMaxPendingOrders()) {
            throw new BizException(ErrorCode.PENDING_ORDER_LIMIT, "待响应订单已达上限");
        }

        int rentDays = requireDays(req.rentDays());
        LocalDate startDate = requireStart(req.startDate());
        long baseRent = requireRent(req.baseRentCents());
        long deposit = requireDeposit(req.depositCents());
        LocalDate returnDue = orderService.validateRentalPeriod(item, startDate, rentDays);
        orderService.requireMeetingPlace(req.meetingPlaceId());
        requireMeetingTime(req.meetingTime());
        requireNote(req.agreementNote());

        long serviceFee = item.getServiceFeeCents();
        Long serviceUid = props.getPlatform().getServiceUid();
        long dueAtReturn = (serviceFee > 0 && serviceUid != null) ? serviceFee : 0L;
        long dueAtHandover = baseRent + deposit;
        OrderDto.ExpectedTotals exp = req.expectedTotals();
        if (exp == null || nz(exp.dueAtHandoverCents()) != dueAtHandover
                || nz(exp.dueAtReturnCents()) != dueAtReturn
                || nz(exp.depositCents()) != deposit) {
            throw new BizException(ErrorCode.QUOTE_CHANGED, "金额已变化，请重新确认试算结果");
        }

        if (req.sourceDemandId() != null
                && !demandQueryPort.isOrderableDemand(req.sourceDemandId(), me)) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "求租需求不可用");
        }

        // 同一商品已有一份待确认约定：撤回后重新提交
        if (orderRepository.existsByItemIdAndBuyerIdAndOrderTypeAndStage(
                item.getId(), me, OrderType.RENTAL, OrderStage.PENDING_RESPONSE)) {
            throw new BizException(ErrorCode.AGREEMENT_EXISTS, "该商品已存在待确认约定，请撤回后重新提交");
        }

        TradeOrder order = new TradeOrder();
        order.setOrderNo(TradeOrderService.generateOrderNo());
        order.setBuyerId(me);
        order.setOwnerId(item.getOwnerId());
        order.setItemId(item.getId());
        order.setSourceDemandId(req.sourceDemandId());
        order.setSourceConversationId(conversationId);
        order.setOrderType(OrderType.RENTAL);
        order.setStage(OrderStage.PENDING_RESPONSE);
        order.setRentDays(rentDays);
        order.setBaseRentCents(baseRent);
        order.setDepositCents(deposit);
        order.setStartDate(startDate);
        order.setReturnDueDate(returnDue);
        order.setMeetingPlaceId(req.meetingPlaceId());
        order.setMeetingTime(req.meetingTime());

        Map<String, Object> snap = orderService.buildSnapshot(item, OrderType.RENTAL);
        Map<String, Object> agreement = new LinkedHashMap<>();
        agreement.put("note", req.agreementNote() == null ? "" : req.agreementNote().trim());
        agreement.put("startDate", startDate.toString());
        agreement.put("rentDays", rentDays);
        agreement.put("returnDueDate", returnDue.toString());
        agreement.put("meetingPlaceId", req.meetingPlaceId());
        agreement.put("meetingTime", req.meetingTime() == null ? null : req.meetingTime().toString());
        agreement.put("baseRentCents", baseRent);
        agreement.put("depositCents", deposit);
        agreement.put("serviceFeeCents", serviceFee);
        agreement.put("serviceFeeNote", item.getServiceFeeNote());
        agreement.put("serviceUid", serviceUid);
        agreement.put("dueAtHandoverCents", dueAtHandover);
        agreement.put("dueAtReturnCents", dueAtReturn);
        snap.put("agreement", agreement);
        order.setSnapshot(snap);

        order.setIdempotencyKey(req.idempotencyKey());
        order.setResponseDeadlineAt(Instant.now().plus(props.getTrade().getResponseTimeout()));
        try {
            order = orderRepository.saveAndFlush(order);
        } catch (DataIntegrityViolationException ex) {
            // 并发同 key：返回原约定；待确认唯一约束冲突：提示撤回后重提；其余上抛
            Optional<TradeOrder> concurrent = orderRepository.findByBuyerIdAndIdempotencyKey(me, req.idempotencyKey());
            if (concurrent.isPresent()) {
                return toCreateResponse(concurrent.get(), false);
            }
            if (orderRepository.existsByItemIdAndBuyerIdAndOrderTypeAndStage(
                    item.getId(), me, OrderType.RENTAL, OrderStage.PENDING_RESPONSE)) {
                throw new BizException(ErrorCode.AGREEMENT_EXISTS, "该商品已存在待确认约定，请撤回后重新提交");
            }
            throw ex;
        }

        long eventId = orderService.recordEvent(order, "AGREEMENT_SUBMITTED", null,
                OrderStage.PENDING_RESPONSE.name(), me, null,
                Map.of("baseRentCents", baseRent, "depositCents", deposit, "rentDays", rentDays));
        orderService.notify(order, order.getOwnerId(), "RENTAL_AGREEMENT_SUBMITTED",
                "RENTAL_AGREEMENT_SUBMITTED:" + eventId, "新租赁约定",
                "收到「" + item.getTitle() + "」的租赁约定（租金 " + (baseRent / 100) + " 元、押金 "
                        + (deposit / 100) + " 元、租期 " + rentDays + " 天），请在 "
                        + props.getTrade().getResponseTimeout().toMinutes() + " 分钟内确认。",
                order.getId());
        return toCreateResponse(order, true);
    }

    /** 后台排查（REVIEWER/ADMIN）：会话的租赁约定记录，无参与者校验。 */
    @Transactional(readOnly = true)
    public RentalAgreementDto.ListResponse adminList(long conversationId, PageQuery page) {
        Conversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "会话不存在"));
        if (conv.getKind() != Conversation.Kind.ITEM || conv.getItemId() == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "该会话不是商品会话");
        }
        Page<TradeOrder> p = orderRepository.agreementPage(conversationId, page.toPageable());
        List<RentalAgreementDto.Summary> items = new ArrayList<>();
        for (TradeOrder o : p.getContent()) {
            items.add(toSummary(o, 0L));
        }
        RentalAgreementDto.Summary currentPending = orderRepository
                .findFirstBySourceConversationIdAndOrderTypeAndStage(
                        conversationId, OrderType.RENTAL, OrderStage.PENDING_RESPONSE)
                .map(o -> toSummary(o, 0L)).orElse(null);
        return new RentalAgreementDto.ListResponse(
                PageResponse.of(items, p.getNumber(), p.getSize(), p.getTotalElements()),
                currentPending);
    }

    /** 约定记录（参与者）：标准分页 + 当前待确认约定。 */
    @Transactional(readOnly = true)
    public RentalAgreementDto.ListResponse list(long me, long conversationId, PageQuery page) {
        Conversation conv = requireRenterConversation(conversationId, me);
        Page<TradeOrder> p = orderRepository.agreementPage(conversationId, page.toPageable());
        List<RentalAgreementDto.Summary> items = new ArrayList<>(p.getContent().size());
        for (TradeOrder o : p.getContent()) {
            items.add(toSummary(o, me));
        }
        RentalAgreementDto.Summary currentPending = orderRepository
                .findFirstBySourceConversationIdAndOrderTypeAndStage(
                        conversationId, OrderType.RENTAL, OrderStage.PENDING_RESPONSE)
                .map(o -> toSummary(o, me)).orElse(null);
        return new RentalAgreementDto.ListResponse(
                PageResponse.of(items, p.getNumber(), p.getSize(), p.getTotalElements()),
                currentPending);
    }

    // ---------- 内部工具 ----------

    private Conversation requireRenterConversation(long conversationId, long me) {
        Conversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "会话不存在"));
        if (!conv.isParticipant(me)) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        if (conv.getKind() != Conversation.Kind.ITEM || conv.getItemId() == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "租赁约定只能在商品会话中发起");
        }
        return conv;
    }

    /** 会话参与者且为租客，商品可交易（APPROVED、AVAILABLE、forRent）。 */
    private Item requireTradeableRenterItem(long conversationId, long me) {
        Conversation conv = requireRenterConversation(conversationId, me);
        Item item = itemRepository.findById(conv.getItemId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        if (item.getOwnerId().equals(me)) {
            throw new BizException(ErrorCode.FORBIDDEN, "物主不能对自己发布的商品提交租赁约定");
        }
        if (item.getReviewStatus() != ReviewStatus.APPROVED) {
            throw new BizException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        if (item.getAvailability() == Availability.SOLD) {
            throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品已售出");
        }
        if (item.getAvailability() != Availability.AVAILABLE) {
            throw new BizException(ErrorCode.ITEM_OCCUPIED, "商品已被占用");
        }
        if (!Boolean.TRUE.equals(item.getForRent())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "商品不支持出租");
        }
        return item;
    }

    private static int requireDays(Integer days) {
        if (days == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "rentDays 必填");
        }
        return days;
    }

    private static LocalDate requireStart(LocalDate startDate) {
        if (startDate == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "startDate 必填");
        }
        return startDate;
    }

    private static long requireRent(Long baseRentCents) {
        if (baseRentCents == null || baseRentCents <= 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "约定总租金须为正整数（单位分）");
        }
        return baseRentCents;
    }

    private static long requireDeposit(Long depositCents) {
        long v = nz(depositCents);
        if (v < 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "约定押金不能为负");
        }
        return v;
    }

    private static void requireMeetingTime(Instant meetingTime) {
        if (meetingTime == null || meetingTime.isBefore(Instant.now())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "交接时间必填且不能早于当前时间");
        }
    }

    private static void requireNote(String note) {
        if (note != null && note.trim().length() > 500) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "约定说明不超过 500 字");
        }
    }

    private static void requireText(String s, String msg) {
        if (s == null || s.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, msg);
        }
    }

    private static boolean noteEquals(TradeOrder o, String note) {
        Object stored = o.getSnapshot().get("agreement") instanceof Map<?, ?> a ? a.get("note") : null;
        return Objects.equals(stored == null ? null : stored.toString(),
                note == null ? "" : note.trim());
    }

    private RentalAgreementDto.Summary toSummary(TradeOrder o, long viewerId) {
        @SuppressWarnings("unchecked")
        Map<String, Object> agreement =
                o.getSnapshot().get("agreement") instanceof Map<?, ?> a ? (Map<String, Object>) a : Map.of();
        long baseRent = TradeOrderService.asLong(agreement.get("baseRentCents"), o.getBaseRentCents());
        long deposit = TradeOrderService.asLong(agreement.get("depositCents"), o.getDepositCents());
        return new RentalAgreementDto.Summary(
                String.valueOf(o.getId()), o.getOrderNo(), o.getStage().name(),
                o.getRentDays(), o.getStartDate(), o.getReturnDueDate(),
                baseRent, deposit, baseRent + deposit,
                agreement.get("note") instanceof String s ? s : "",
                orderService.placeName(o.getMeetingPlaceId()), o.getMeetingTime(),
                o.getResponseDeadlineAt(), o.getCreatedAt(),
                pendingActions(o, viewerId));
    }

    /** 待确认约定的允许动作（物主：accept/reject；租客：withdraw）；其余状态空。 */
    private List<String> pendingActions(TradeOrder o, long viewerId) {
        if (o.getStage() != OrderStage.PENDING_RESPONSE) {
            return List.of();
        }
        return o.getOwnerId().equals(viewerId) ? List.of("accept", "reject") : List.of("withdraw");
    }

    private OrderDto.CreateResponse toCreateResponse(TradeOrder o, boolean created) {
        return new OrderDto.CreateResponse(String.valueOf(o.getId()), o.getOrderNo(),
                o.getStage().name(), o.getResponseDeadlineAt(), created);
    }

    private static long nz(Long v) {
        return v == null ? 0L : v;
    }
}
