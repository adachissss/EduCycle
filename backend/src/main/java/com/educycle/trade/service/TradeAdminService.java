package com.educycle.trade.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.dto.OrderAdminDto;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.TradeOrderRepository;
import com.educycle.infrastructure.web.CurrentUser;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 后台订单管理（05 §3.7）：列表、详情、异常关单。 */
@Service
public class TradeAdminService {

    private final TradeOrderRepository orderRepository;
    private final AppUserRepository userRepository;
    private final TradeOrderService orderService;
    private final TradeCompletionService completionService;
    private final AuditService auditService;

    public TradeAdminService(TradeOrderRepository orderRepository,
                             AppUserRepository userRepository,
                             TradeOrderService orderService,
                             TradeCompletionService completionService,
                             AuditService auditService) {
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.orderService = orderService;
        this.completionService = completionService;
        this.auditService = auditService;
    }

    /** 后台订单查询：stage/orderType/dispute/buyer/owner/created 区间过滤。 */
    @Transactional(readOnly = true)
    public PageResponse<OrderAdminDto.ListItem> list(String stage, String orderType, Boolean dispute,
                                                     Long buyerId, Long ownerId,
                                                     Instant createdFrom, Instant createdTo,
                                                     PageQuery query) {
        Page<TradeOrder> page = orderRepository.adminPage(
                parseStage(stage), parseOrderType(orderType), dispute, buyerId, ownerId,
                createdFrom == null ? Instant.EPOCH : createdFrom,
                createdTo == null ? Instant.parse("2999-12-31T23:59:59Z") : createdTo,
                query.toPageable());
        List<OrderAdminDto.ListItem> items = new ArrayList<>();
        for (TradeOrder o : page.getContent()) {
            String buyerName = nameOf(o.getBuyerId());
            String ownerName = nameOf(o.getOwnerId());
            Object title = o.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
            items.add(new OrderAdminDto.ListItem(
                    String.valueOf(o.getId()), o.getOrderNo(), o.getOrderType().name(),
                    o.getStage().name(), o.getDisputeFlag(),
                    String.valueOf(o.getItemId()), title == null ? "" : title.toString(),
                    o.getBuyerId(), buyerName, o.getOwnerId(), ownerName,
                    orderService.totalCents(o), o.getCreatedAt(), o.getUpdatedAt()));
        }
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** 后台详情：学生端详情（backend=true 放开参与者限制）。 */
    @Transactional(readOnly = true)
    public com.educycle.trade.dto.OrderDto.DetailResponse detail(long orderId) {
        return orderService.detail(0, orderId, true);
    }

    /**
     * 异常关单（05 §3.7）：释放占用 + 商品按实置状态 + 记录关单要素；
     * 相关纠纷在案件模块记录，不在订单表重复存储。
     */
    @Transactional
    public void abnormalClose(CurrentUser admin, long orderId, OrderAdminDto.AbnormalCloseRequest req) {
        TradeOrder order = orderRepository.lockById(orderId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束");
        }
        String fromStage = order.getStage().name();
        order.setStage(OrderStage.ABNORMAL_CLOSED);
        order.setAbnormalClosedAt(Instant.now());
        order.setAbnormalReason(req.reason());
        Map<String, Object> details = new HashMap<>();
        details.put("itemWhereabouts", req.itemWhereabouts());
        details.put("itemAvailability", req.itemAvailability());
        details.put("fundSummary", req.fundSummary());
        details.put("caseIds", req.caseIds() == null ? List.of() : req.caseIds());
        order.setAbnormalDetails(details);
        orderService.recordEvent(order, "ORDER_ABNORMAL_CLOSED", fromStage,
                OrderStage.ABNORMAL_CLOSED.name(), admin.id(), req.reason(), details);
        Availability target = parseAvailability(req.itemAvailability(),
                order.getOrderType() == com.educycle.trade.domain.OrderType.SALE ? Availability.SOLD : Availability.OFF_SHELF);
        orderService.releaseOccupancy(order, target);
        orderService.saveOrder(order);
        orderService.notify(order, order.getBuyerId(), "ORDER_ABNORMAL_CLOSED",
                "ORDER_ABNORMAL_CLOSED:" + orderId, "订单异常关闭",
                "「" + title(order) + "」的订单被平台异常关闭：" + req.reason(), orderId);
        orderService.notify(order, order.getOwnerId(), "ORDER_ABNORMAL_CLOSED_O",
                "ORDER_ABNORMAL_CLOSED_O:" + orderId, "订单异常关闭",
                "「" + title(order) + "」的订单被平台异常关闭：" + req.reason(), orderId);
        auditService.record(admin.id(), AuditActions.TRADE_ORDER_ABNORMAL_CLOSE, "order", orderId,
                req.reason(), details);
        completionService.evaluate(orderId);
    }

    private static Availability parseAvailability(String s, Availability fallback) {
        if (!StringUtils.hasText(s)) {
            return fallback;
        }
        try {
            return Availability.valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private String nameOf(long userId) {
        return userRepository.findById(userId).map(AppUser::getNickname).orElse("?");
    }

    private static String title(TradeOrder order) {
        Object t = order.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
        return t == null ? "订单" : t.toString();
    }

    private static OrderStage parseStage(String v) {
        return parseEnum(OrderStage.class, v);
    }

    private static OrderType parseOrderType(String v) {
        return parseEnum(OrderType.class, v);
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, v.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "取值非法: " + v);
        }
    }
}
