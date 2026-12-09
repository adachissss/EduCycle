package com.educycle.trade.service;

import com.educycle.account.domain.AppUser;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Item;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.dto.OrderDto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 交易核心（05 §3）：交易约定确认/拒绝/撤回、锁定占用、列表、详情。
 * 交易创建入口为会话约定（TradeAgreementService）；并发规则：先订单行锁、后商品行锁。
 */
public interface TradeOrderService {

    /** 面交地点引用：平台面交点 id 或学生自定义文本，二者互斥。 */
    record PlaceRef(Long id, String text) {
    }

    /**
     * 确认约定（买家或卖家）：对当前修订号的确认；双方确认同一修订且商品仍可交易时，
     * 同事务锁定（商品占用 + 进入待交接）。读取卡片不代表同意约定。
     */
    void accept(long actorId, long orderId, Integer revision);

    /** 拒绝约定：仅非发起方可拒绝（相对发起人），reason 必填。 */
    void reject(long actorId, long orderId, String reason);

    /** 撤回约定：PENDING_RESPONSE，仅发起方可撤回。 */
    void withdraw(long actorId, long orderId);

    /** 订单列表：tab 映射角色视角。 */
    PageResponse<OrderDto.ListItem> list(long me, String tab, String stage, PageQuery query);

    /** 订单详情：仅参与者与后台。 */
    OrderDto.DetailResponse detail(long viewerId, long orderId, boolean backend);

    /** 响应超时检查+自动取消（独立事务）：已超时则取消并提交，返回订单最新状态。 */
    TradeOrder expireResponseIfTimeout(long orderId);

    TradeOrder requireParticipant(long orderId, long userId, boolean writeLock);

    /** 写权限：学生端写接口仅限订单实际参与方（买家/物主）；后台账号不在此放行（后台动作统一走 /api/v1/admin/**）。 */
    TradeOrder requireTrader(long orderId, long userId, boolean writeLock);

    void saveOrder(TradeOrder order);

    TradeOrder requireOrder(long orderId);

    boolean isBackend(long userId);

    /** 释放占用 + 商品恢复 AVAILABLE（调用方须已持有订单行锁，同事务）。 */
    void releaseOccupancy(TradeOrder order);

    /** 释放占用并置商品为目标状态（取消→AVAILABLE；完成 SALE→SOLD / RENTAL→归还状态）。
     *  仅释放本订单拥有的占用；未占用商品的订单（如待确认租赁约定）取消不改变商品状态。 */
    void releaseOccupancy(TradeOrder order, Availability target);

    /** 取消订单（释放占用 + 事件 + 通知），stage 条件由调用方保证；返回事件 ID。 */
    long cancel(TradeOrder order, String fromStage, String toStage,
                String reason, Long cancelledBy, String eventType, Map<String, Object> details);

    long recordEvent(TradeOrder order, String eventType, String fromStage, String toStage,
                     Long actorId, String reason, Map<String, Object> details);

    void notify(TradeOrder order, long userId, String type, String eventKey,
                String title, String body, Long refId);

    /** 下单快照（05 §1）。 */
    Map<String, Object> buildSnapshot(Item item, OrderType type);

    Map<String, Object> currentNotice();

    List<Long> itemImageIds(long itemId);

    AppUser requireUser(long userId);

    /** 租期校验（交易约定共用口径）：起租不早于今天、1–30 天、满足商品租期范围；返回应还日期。 */
    LocalDate validateRentalPeriod(Item item, LocalDate startDate, int rentDays);

    void requireMeetingPlace(Long placeId);

    String placeName(Long placeId);

    /** 校验并归一化面交地点：平台面交点优先，其次自定义文本（1–40 字）。 */
    PlaceRef resolvePlace(Long placeId, String placeText);

    /** 同上，可指定字段名用于错误提示（如「归还地点」）。 */
    PlaceRef resolvePlace(Long placeId, String placeText, String label);

    /** 面交地点展示：自定义文本优先，其次平台面交点名称。 */
    String placeDisplay(Long placeId, String placeText);

    String titleOf(TradeOrder o);

    /** 订单总额（面交处理金额：SALE=最终价；RENTAL=总租金+押金），线下处理，平台不经手。 */
    long totalCents(TradeOrder o);

    /** 允许动作（05 §3.2）：按“是否约定发起人”给出；与约定卡片动作一致。 */
    List<String> allowedActions(TradeOrder o, long viewerId, boolean backend);

    static OrderType parseOrderType(String s) {
        try {
            return OrderType.valueOf(s == null ? "" : s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "orderType 取值应为 SALE 或 RENTAL");
        }
    }
}
