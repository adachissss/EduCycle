package com.educycle.trade.service;

import com.educycle.account.domain.AppUser;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.governance.service.UserCapabilityService;
import com.educycle.infrastructure.common.DemandContactPort;
import com.educycle.infrastructure.common.DemandQueryPort;
import com.educycle.infrastructure.common.TradeCardMessagePort;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.ratelimit.RateLimitScenario;
import com.educycle.infrastructure.ratelimit.RateLimiter;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.messaging.domain.Conversation;
import com.educycle.messaging.repository.ConversationRepository;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.dto.TradeAgreementDto;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 聊天交易约定（05 §3.5）：ITEM 会话任一参与者（物主或买方）均可发起出售/租赁约定，
 * 订单归属恒为物主/买方，initiator_id 记录发起方；发起方提交条款即确认自己那一份，
 * 修改使修订号 +1 并由修改方重新确认、清空对方确认；双方确认同一修订后锁定并占用商品。
 * 待确认约定不占用商品、不生成款项；每会话至多一份待确认约定。
 */
@Service
public class TradeAgreementService {

    private final ConversationRepository conversationRepository;
    private final TradeOrderService orderService;
    private final TradeOrderRepository orderRepository;
    private final ItemRepository itemRepository;
    private final UserCapabilityService capabilityService;
    private final RateLimiter rateLimiter;
    private final EduCycleProperties props;
    private final DemandQueryPort demandQueryPort;
    private final DemandContactPort demandContactPort;
    private final TradeCardMessagePort cardMessagePort;

    public TradeAgreementService(ConversationRepository conversationRepository,
                                 TradeOrderService orderService,
                                 TradeOrderRepository orderRepository,
                                 ItemRepository itemRepository,
                                 UserCapabilityService capabilityService,
                                 RateLimiter rateLimiter,
                                 EduCycleProperties props,
                                 DemandQueryPort demandQueryPort,
                                 DemandContactPort demandContactPort,
                                 TradeCardMessagePort cardMessagePort) {
        this.conversationRepository = conversationRepository;
        this.orderService = orderService;
        this.orderRepository = orderRepository;
        this.itemRepository = itemRepository;
        this.capabilityService = capabilityService;
        this.rateLimiter = rateLimiter;
        this.props = props;
        this.demandQueryPort = demandQueryPort;
        this.demandContactPort = demandContactPort;
        this.cardMessagePort = cardMessagePort;
    }

    /**
     * 发送交易约定：
     * - ITEM 商品会话：任一参与者发起，商品取会话商品，订单物主/买方按会话席位推导；
     * - DEMAND 求租沟通会话：由联系人物主发起，必须在请求中选择自己的在租商品，订单仍归属该物主与求租者。
     */
    @Transactional
    public TradeAgreementDto.Summary send(long actorId, long conversationId, TradeAgreementDto.SendRequest req) {
        requireText(req.idempotencyKey(), "idempotencyKey 必填");
        Conversation conv = requireConversation(conversationId, actorId);
        AppUser actor = orderService.requireUser(actorId);
        capabilityService.requireCanPerform(actor);
        capabilityService.requireCanCreateOrder(actor);

        Item item;
        long ownerId;
        long buyerId;
        Long demandId;
        OrderType type;
        if (conv.getKind() == Conversation.Kind.DEMAND) {
            if (req.itemId() == null) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "发起求租约定需选择商品");
            }
            item = requireTradeableItem(req.itemId());
            if (!item.getOwnerId().equals(actorId)) {
                throw new BizException(ErrorCode.FORBIDDEN, "只能使用自己的商品发起约定");
            }
            if (!Boolean.TRUE.equals(item.getForRent())) {
                throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品不支持出租");
            }
            if (req.orderType() != null && !req.orderType().isBlank()
                    && !OrderType.RENTAL.name().equalsIgnoreCase(req.orderType().trim())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "求租沟通只能发起租赁约定");
            }
            type = OrderType.RENTAL;
            ownerId = actorId;
            buyerId = otherParticipant(conv, actorId);
            demandId = conv.getSourceDemandId();
            if (demandId == null) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "求租沟通会话缺少来源需求");
            }
            DemandQueryPort.DemandRef demand = demandQueryPort.findDemand(demandId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
            if (demand.publisherId() != buyerId) {
                throw new BizException(ErrorCode.FORBIDDEN, "发起方必须是商品物主");
            }
        } else {
            item = requireTradeableItem(conv.getItemId());
            ownerId = item.getOwnerId();
            if (!conv.isParticipant(ownerId)) {
                throw new BizException(ErrorCode.FORBIDDEN, "商品物主不在该会话");
            }
            buyerId = otherParticipant(conv, ownerId);
            type = parseType(req.orderType(), item);
            demandId = conv.getSourceDemandId() != null ? conv.getSourceDemandId() : req.sourceDemandId();
        }

        Terms t = resolveTerms(item, type, req.finalPriceCents(), req.baseRentCents(), req.depositCents(),
                req.rentDays(), req.startDate(),
                req.meetingPlaceId(), req.meetingPlaceText(), req.meetingTime(),
                req.returnMeetingPlaceId(), req.returnMeetingPlaceText(), req.returnMeetingTime(),
                req.agreementNote());
        Instant responseDeadline = deadlineAt(t.meetingTime());
        Map<String, Object> agreement = agreementSnapshot(t, responseDeadline);

        // 幂等前置：同 key 同内容返回原约定（幂等键归属发起方）
        Optional<TradeOrder> existing = orderRepository.findByInitiatorIdAndIdempotencyKey(actorId, req.idempotencyKey());
        if (existing.isPresent()) {
            if (sameContent(existing.get(), conversationId, type, item.getId(), t, req.agreementNote())) {
                return toSummary(existing.get(), actorId);
            }
            throw new BizException(ErrorCode.DUPLICATE_CLIENT_KEY, "幂等键已用于不同内容的约定");
        }

        rateLimiter.check(RateLimitScenario.ORDER_CREATE, String.valueOf(actorId));
        // 来源求租：需求结束（成交/过期）后禁止再发起
        if (demandId != null && !demandQueryPort.isOrderableDemand(demandId, buyerId)) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, demandQueryPort.unavailableReason(demandId));
        }
        if (orderRepository.existsBySourceConversationIdAndStage(conversationId, OrderStage.PENDING_RESPONSE)) {
            throw new BizException(ErrorCode.AGREEMENT_EXISTS, "该会话已存在待确认约定，请撤回后重新发起");
        }

        TradeOrder order = new TradeOrder();
        order.setOrderNo(TradeOrderService.generateOrderNo());
        order.setBuyerId(buyerId);
        order.setOwnerId(ownerId);
        order.setInitiatorId(actorId);
        order.setItemId(item.getId());
        order.setSourceDemandId(demandId);
        order.setSourceConversationId(conversationId);
        order.setOrderType(type);
        order.setStage(OrderStage.PENDING_RESPONSE);
        applyTerms(order, t);
        order.setSnapshot(buildSnapshot(item, type, agreement));
        order.setIdempotencyKey(req.idempotencyKey());
        order.setAgreementRevision(1);
        order.setResponseDeadlineAt(responseDeadline);
        // 发起方提交条款即视为确认自己那一份；对方确认同一修订后锁定
        confirmSide(order, actorId);
        try {
            order = orderRepository.saveAndFlush(order);
        } catch (DataIntegrityViolationException ex) {
            Optional<TradeOrder> concurrent = orderRepository.findByInitiatorIdAndIdempotencyKey(actorId, req.idempotencyKey());
            if (concurrent.isPresent()) {
                return toSummary(concurrent.get(), actorId);
            }
            if (orderRepository.existsBySourceConversationIdAndStage(conversationId, OrderStage.PENDING_RESPONSE)) {
                throw new BizException(ErrorCode.AGREEMENT_EXISTS, "该会话已存在待确认约定，请撤回后重新发起");
            }
            throw ex;
        }
        // 求租联系人回应列表回填实际商品（无联系记录时忽略）
        if (demandId != null) {
            demandContactPort.bindItem(demandId, ownerId, item.getId());
        }
        // 求租会话的优先商品更新为实际成交商品，会话头部/后续修改保持一致
        if (conv.getKind() == Conversation.Kind.DEMAND
                && (conv.getItemId() == null || !conv.getItemId().equals(item.getId()))) {
            conv.setItemId(item.getId());
            conversationRepository.save(conv);
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("orderType", type.name());
        details.put("agreementRevision", 1);
        details.put("agreement", agreement);
        details.put("initiatorId", actorId);
        details.put("initiatedBy", order.initiatedBy());
        long eventId = orderService.recordEvent(order, "AGREEMENT_SENT", null,
                OrderStage.PENDING_RESPONSE.name(), actorId, null, details);
        orderService.notify(order, otherParticipant(conv, actorId), "AGREEMENT_SENT", "AGREEMENT_SENT:" + eventId,
                "收到交易约定", cardText(order, "发送了") + "，请查看并确认。", order.getId());
        sendCard(order, actorId, "发送了", eventId);
        return toSummary(order, actorId);
    }

    /** 修改约定：参与者均可；修订号 +1，清空双方确认，按最新面交时间重算截止。 */
    @Transactional
    public TradeAgreementDto.Summary edit(long actorId, long conversationId, long agreementId,
                                          TradeAgreementDto.EditRequest req) {
        TradeOrder order = orderService.requireTrader(agreementId, actorId, true);
        if (order.getSourceConversationId() == null || !order.getSourceConversationId().equals(conversationId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "约定不属于该会话");
        }
        if (order.getStage() != OrderStage.PENDING_RESPONSE) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "约定已锁定，不能修改");
        }
        if (req.revision() == null || req.revision() != order.getAgreementRevision()) {
            throw new BizException(ErrorCode.QUOTE_CHANGED, "约定已更新，请按最新内容修改");
        }
        capabilityService.requireCanPerform(orderService.requireUser(actorId));

        Item item = itemRepository.findById(order.getItemId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        OrderType type = order.getOrderType();
        Terms t = resolveTerms(item, type, req.finalPriceCents(), req.baseRentCents(), req.depositCents(),
                req.rentDays(), req.startDate(),
                req.meetingPlaceId(), req.meetingPlaceText(), req.meetingTime(),
                req.returnMeetingPlaceId(), req.returnMeetingPlaceText(), req.returnMeetingTime(),
                req.agreementNote());
        Instant responseDeadline = deadlineAt(t.meetingTime());
        Map<String, Object> agreement = agreementSnapshot(t, responseDeadline);

        applyTerms(order, t);
        Map<String, Object> snap = order.getSnapshot();
        snap.put("agreement", agreement);
        order.setSnapshot(snap);
        order.setAgreementRevision(order.getAgreementRevision() + 1);
        // 修改方提交新条款即确认新修订，对方此前的确认失效
        order.setOwnerConfirmedAt(null);
        order.setBuyerConfirmedAt(null);
        confirmSide(order, actorId);
        order.setResponseDeadlineAt(responseDeadline);
        orderService.saveOrder(order);

        long eventId = orderService.recordEvent(order, "AGREEMENT_UPDATED",
                OrderStage.PENDING_RESPONSE.name(), OrderStage.PENDING_RESPONSE.name(),
                actorId, null, Map.of("agreementRevision", order.getAgreementRevision(), "agreement", agreement));
        orderService.notify(order, other(order, actorId), "AGREEMENT_UPDATED",
                "AGREEMENT_UPDATED:" + eventId, "交易约定已修改",
                cardText(order, "修改了") + "，此前的确认已失效，请重新确认。", order.getId());
        sendCard(order, actorId, "修改了（第 " + order.getAgreementRevision() + " 版）", eventId);
        return toSummary(order, actorId);
    }

    /** 约定记录（参与者）：标准分页 + 当前待双方确认的约定。 */
    @Transactional(readOnly = true)
    public TradeAgreementDto.ListResponse list(long me, long conversationId, PageQuery page) {
        requireConversation(conversationId, me);
        return doList(conversationId, me, page);
    }

    /** 后台排查（REVIEWER/ADMIN）：会话的约定记录，无参与者校验。 */
    @Transactional(readOnly = true)
    public TradeAgreementDto.ListResponse adminList(long conversationId, PageQuery page) {
        requireConversation(conversationId, 0L);
        return doList(conversationId, 0L, page);
    }

    private TradeAgreementDto.ListResponse doList(long conversationId, long viewerId, PageQuery page) {
        Page<TradeOrder> p = orderRepository.agreementPage(conversationId, page.toPageable());
        List<TradeAgreementDto.Summary> items = new ArrayList<>(p.getContent().size());
        for (TradeOrder o : p.getContent()) {
            items.add(toSummary(o, viewerId));
        }
        TradeAgreementDto.Summary currentPending = orderRepository
                .findFirstBySourceConversationIdAndStage(conversationId, OrderStage.PENDING_RESPONSE)
                .map(o -> toSummary(o, viewerId)).orElse(null);
        return new TradeAgreementDto.ListResponse(
                PageResponse.of(items, p.getNumber(), p.getSize(), p.getTotalElements()), currentPending);
    }

    // ---------- 内部工具 ----------

    private static OrderType parseType(String s, Item item) {
        OrderType type = TradeOrderService.parseOrderType(s);
        if (type == OrderType.SALE && !Boolean.TRUE.equals(item.getForSale())
                || type == OrderType.RENTAL && !Boolean.TRUE.equals(item.getForRent())) {
            throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品不支持该交易方式");
        }
        return type;
    }

    private static long otherParticipant(Conversation conv, long selfId) {
        return conv.getParticipant1Id().equals(selfId) ? conv.getParticipant2Id() : conv.getParticipant1Id();
    }

    private static long other(TradeOrder order, long selfId) {
        return order.getBuyerId().equals(selfId) ? order.getOwnerId() : order.getBuyerId();
    }

    /** 参与者会话（ITEM 且含商品）；me=0 为后台视角，跳过参与者校验。 */
    private Conversation requireConversation(long conversationId, long me) {
        Conversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "会话不存在"));
        if (me != 0L && !conv.isParticipant(me)) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        if (conv.getKind() == Conversation.Kind.DEMAND) {
            if (conv.getSourceDemandId() == null) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "求租沟通会话缺少来源需求");
            }
            return conv;
        }
        if (conv.getKind() != Conversation.Kind.ITEM || conv.getItemId() == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "交易约定只能在商品会话或求租沟通会话中发起");
        }
        return conv;
    }

    /** 商品可交易：APPROVED 且 AVAILABLE（发起资格由会话参与者判定）。 */
    private Item requireTradeableItem(Long itemId) {
        Item item = itemRepository.findById(itemId)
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
        return item;
    }

    /** 记录参与者本人对当前修订的确认（发起/修改方自动确认自己那一份）。 */
    private static void confirmSide(TradeOrder order, long actorId) {
        if (order.getOwnerId().equals(actorId)) {
            order.setOwnerConfirmedAt(Instant.now());
        } else if (order.getBuyerId().equals(actorId)) {
            order.setBuyerConfirmedAt(Instant.now());
        }
    }

    /** 约定条件（内部）；缺省值按商品当前价补全。 */
    private record Terms(Long listPriceCents, Long finalPriceCents, Long baseRentCents, Long depositCents,
                         int rentDays, LocalDate startDate, LocalDate returnDueDate,
                         Long meetingPlaceId, String meetingPlaceText, Instant meetingTime,
                         Long returnMeetingPlaceId, String returnMeetingPlaceText, Instant returnMeetingTime,
                         String agreementNote, Long dueAtHandoverCents, Long dueAtReturnCents) {
    }

    /** 解析并校验约定条件（发送与修改共用）。 */
    private Terms resolveTerms(Item item, OrderType type, Long finalPrice, Long baseRent, Long deposit,
                               Integer rentDays, LocalDate startDate,
                               Long meetingPlaceId, String meetingPlaceText,
                               Instant meetingTime,
                               Long returnMeetingPlaceId, String returnMeetingPlaceText, Instant returnMeetingTime,
                               String note) {
        if (note != null && note.trim().length() > 500) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "约定说明不超过 500 字");
        }
        TradeOrderService.PlaceRef place = orderService.resolvePlace(meetingPlaceId, meetingPlaceText);
        requireMeetingTime(meetingTime);
        String agreementNote = note == null ? "" : note.trim();

        if (type == OrderType.SALE) {
            long price = finalPrice == null ? item.getSalePriceCents() : finalPrice;
            if (price <= 0) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "约定成交价须为正整数（单位分）");
            }
            return new Terms(item.getSalePriceCents(), price, 0L, 0L, 0, null, null,
                    place.id(), place.text(), meetingTime, null, null, null, agreementNote, price, 0L);
        }

        if (rentDays == null || startDate == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "租赁约定需填写租期与开始日期");
        }
        LocalDate returnDue = orderService.validateRentalPeriod(item, startDate, rentDays);
        long rent = baseRent == null ? item.getDailyRentCents() * rentDays : baseRent;
        if (rent <= 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "约定总租金须为正整数（单位分）");
        }
        long dep = deposit == null ? item.getDepositCents() : deposit;
        if (dep < 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "约定押金不能为负");
        }
        // 归还地点留空 = 同面交地点；填写则独立校验
        boolean hasReturnPlace = returnMeetingPlaceId != null
                || (returnMeetingPlaceText != null && !returnMeetingPlaceText.isBlank());
        TradeOrderService.PlaceRef returnPlace = hasReturnPlace
                ? orderService.resolvePlace(returnMeetingPlaceId, returnMeetingPlaceText)
                : place;
        Instant rTime = returnMeetingTime == null
                ? LocalDateTime.of(returnDue, LocalTime.ofInstant(meetingTime, TradeOrderService.ZONE))
                        .atZone(TradeOrderService.ZONE).toInstant()
                : returnMeetingTime;
        if (rTime.isBefore(Instant.now())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "归还时间不能早于当前时间");
        }
        return new Terms(item.getSalePriceCents(), 0L, rent, dep, rentDays, startDate, returnDue,
                place.id(), place.text(), meetingTime,
                returnPlace.id(), returnPlace.text(), rTime, agreementNote, rent + dep, 0L);
    }

    private static void applyTerms(TradeOrder order, Terms t) {
        if (order.getOrderType() == OrderType.SALE) {
            order.setUnitPriceCents(t.finalPriceCents());
            order.setRentDays(null);
            order.setBaseRentCents(null);
            order.setDepositCents(0L);
            order.setStartDate(null);
            order.setReturnDueDate(null);
        } else {
            order.setUnitPriceCents(null);
            order.setRentDays(t.rentDays());
            order.setBaseRentCents(t.baseRentCents());
            order.setDepositCents(t.depositCents());
            order.setStartDate(t.startDate());
            order.setReturnDueDate(t.returnDueDate());
        }
        order.setMeetingPlaceId(t.meetingPlaceId());
        order.setMeetingPlaceText(t.meetingPlaceText());
        order.setMeetingTime(t.meetingTime());
        order.setReturnMeetingPlaceId(t.returnMeetingPlaceId());
        order.setReturnMeetingPlaceText(t.returnMeetingPlaceText());
        order.setReturnMeetingTime(t.returnMeetingTime());
    }

    private Map<String, Object> buildSnapshot(Item item, OrderType type, Map<String, Object> agreement) {
        Map<String, Object> snap = orderService.buildSnapshot(item, type);
        snap.put("agreement", agreement);
        return snap;
    }

    private static Map<String, Object> agreementSnapshot(Terms t, Instant responseDeadlineAt) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("listPriceCents", t.listPriceCents());
        a.put("finalPriceCents", t.finalPriceCents());
        a.put("baseRentCents", t.baseRentCents());
        a.put("depositCents", t.depositCents());
        a.put("rentDays", t.rentDays());
        a.put("startDate", t.startDate() == null ? null : t.startDate().toString());
        a.put("returnDueDate", t.returnDueDate() == null ? null : t.returnDueDate().toString());
        a.put("meetingPlaceId", t.meetingPlaceId());
        a.put("meetingPlaceText", t.meetingPlaceText());
        a.put("meetingTime", t.meetingTime() == null ? null : t.meetingTime().toString());
        a.put("returnMeetingPlaceId", t.returnMeetingPlaceId());
        a.put("returnMeetingPlaceText", t.returnMeetingPlaceText());
        a.put("returnMeetingTime", t.returnMeetingTime() == null ? null : t.returnMeetingTime().toString());
        a.put("note", t.agreementNote());
        a.put("dueAtHandoverCents", t.dueAtHandoverCents());
        a.put("dueAtReturnCents", t.dueAtReturnCents());
        a.put("responseDeadlineAt", responseDeadlineAt == null ? null : responseDeadlineAt.toString());
        return a;
    }

    /** 待确认截止：min(now + 响应窗口, 面交时间)。 */
    private Instant deadlineAt(Instant meetingTime) {
        Instant window = Instant.now().plus(props.getTrade().getResponseTimeout());
        return window.isBefore(meetingTime) ? window : meetingTime;
    }

    /** 写交易卡片消息（同事务；读取卡片不代表同意约定）。 */
    private void sendCard(TradeOrder order, long senderId, String verb, long tradeEventId) {
        if (order.getSourceConversationId() != null) {
            cardMessagePort.sendCard(order.getSourceConversationId(), senderId,
                    "【交易约定】" + cardText(order, verb), tradeEventId);
        }
    }

    /** 卡片/通知摘要：「商品」发送了出售约定，成交价 1200 元 / 租赁约定，租金 240 元、押金 100 元、租期 3 天。 */
    static String cardText(TradeOrder o, String verb) {
        String title = o.getSnapshot().get("item") instanceof Map<?, ?> m ? String.valueOf(m.get("title")) : "商品";
        if (o.getOrderType() == OrderType.SALE) {
            return "「" + title + "」" + verb + "出售约定，成交价 "
                    + (o.getUnitPriceCents() == null ? 0 : o.getUnitPriceCents() / 100) + " 元";
        }
        return "「" + title + "」" + verb + "租赁约定，租金 "
                + (o.getBaseRentCents() == null ? 0 : o.getBaseRentCents() / 100) + " 元、押金 "
                + (o.getDepositCents() / 100) + " 元、租期 " + o.getRentDays() + " 天";
    }

    static String kindName(OrderType type) {
        return type == OrderType.SALE ? "出售" : "租赁";
    }

    /** 幂等重放内容比较（按解析后的条件）。 */
    private boolean sameContent(TradeOrder e, long conversationId, OrderType type, long itemId,
                                Terms t, String note) {
        if (e.getSourceConversationId() == null || e.getSourceConversationId() != conversationId
                || e.getOrderType() != type || e.getItemId() == null || e.getItemId() != itemId) {
            return false;
        }
        if (type == OrderType.SALE) {
            return e.getUnitPriceCents() != null && Objects.equals(e.getUnitPriceCents(), t.finalPriceCents())
                    && sameSchedule(e, t) && noteEquals(e, note);
        }
        return e.getBaseRentCents() != null && Objects.equals(e.getBaseRentCents(), t.baseRentCents())
                && Objects.equals(e.getDepositCents(), t.depositCents())
                && Objects.equals(e.getRentDays(), t.rentDays())
                && Objects.equals(e.getStartDate(), t.startDate())
                && sameSchedule(e, t) && noteEquals(e, note);
    }

    private static boolean sameSchedule(TradeOrder e, Terms t) {
        return Objects.equals(e.getMeetingPlaceId(), t.meetingPlaceId())
                && Objects.equals(e.getMeetingPlaceText(), t.meetingPlaceText())
                && Objects.equals(e.getMeetingTime(), t.meetingTime())
                && Objects.equals(e.getReturnMeetingPlaceId(), t.returnMeetingPlaceId())
                && Objects.equals(e.getReturnMeetingPlaceText(), t.returnMeetingPlaceText())
                && Objects.equals(e.getReturnMeetingTime(), t.returnMeetingTime());
    }

    private static boolean noteEquals(TradeOrder o, String note) {
        Object stored = o.getSnapshot().get("agreement") instanceof Map<?, ?> a ? a.get("note") : null;
        return Objects.equals(stored == null ? null : stored.toString(), note == null ? "" : note.trim());
    }

    private static void requireMeetingTime(Instant meetingTime) {
        if (meetingTime == null || meetingTime.isBefore(Instant.now())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "面交时间必填且不能早于当前时间");
        }
    }

    private static void requireText(String s, String msg) {
        if (s == null || s.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, msg);
        }
    }

    // ---------- 展示 ----------

    /** 约定记录（卡片/列表/详情共用）：当前最新条件 + 双方确认进度 + 允许动作。 */
    public TradeAgreementDto.Summary toSummary(TradeOrder o, long viewerId) {
        @SuppressWarnings("unchecked")
        Map<String, Object> a = o.getSnapshot().get("agreement") instanceof Map<?, ?> m
                ? (Map<String, Object>) m : Map.of();
        TradeAgreementDto.Terms terms = new TradeAgreementDto.Terms(
                TradeOrderService.asLong(a.get("listPriceCents"), null),
                o.getUnitPriceCents(),
                o.getBaseRentCents(),
                o.getDepositCents(),
                o.getRentDays(),
                o.getStartDate(),
                o.getReturnDueDate(),
                o.getMeetingPlaceId(),
                orderService.placeDisplay(o.getMeetingPlaceId(), o.getMeetingPlaceText()),
                o.getMeetingTime(),
                o.getReturnMeetingPlaceId(),
                orderService.placeDisplay(o.getReturnMeetingPlaceId(), o.getReturnMeetingPlaceText()),
                o.getReturnMeetingTime(),
                a.get("note") instanceof String s ? s : "",
                TradeOrderService.asLong(a.get("dueAtHandoverCents"), o.getUnitPriceCents()),
                TradeOrderService.asLong(a.get("dueAtReturnCents"), 0L),
                o.getStage() == OrderStage.PENDING_RESPONSE ? o.getResponseDeadlineAt() : null);
        boolean locked = o.getStage() != OrderStage.PENDING_RESPONSE;
        return new TradeAgreementDto.Summary(
                String.valueOf(o.getId()), o.getOrderNo(), o.getOrderType().name(), o.getStage().name(),
                terms, o.getItemId(), orderService.titleOf(o), o.getAgreementRevision(),
                o.getInitiatorId(), o.initiatedBy(),
                o.getOwnerConfirmedAt() != null, o.getBuyerConfirmedAt() != null, locked,
                o.getCreatedAt(), allowedActions(o, viewerId));
    }

    /** 约定允许动作：与订单详情一致（05 §3.2）。 */
    private List<String> allowedActions(TradeOrder o, long viewerId) {
        return orderService.allowedActions(o, viewerId, false);
    }
}
