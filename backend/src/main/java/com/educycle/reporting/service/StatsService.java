package com.educycle.reporting.service;

import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.reporting.dto.StatsDto;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.educycle.infrastructure.persistence.DatabaseTime.fromUtc;

/**
 * 运营统计（09 §3）：读取事实数据，全部为显式 SQL 聚合，指标与表一一对应可追溯。
 * 演示账号（app_user.is_demo）默认不计入汇总统计，includeDemo=true 时显式计入。
 */
@Service
public class StatsService {

    /** 统计期按本地日对齐（Asia/Shanghai）。 */
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 汇总统计排除演示账号：订单任一方为 demo。 */
    private static final String DEMO_EXCLUDE =
            "and o.buyer_id not in (select id from app_user where is_demo = true) "
            + "and o.owner_id not in (select id from app_user where is_demo = true)";

    /** 汇总统计排除演示账号：评价任一方为 demo。 */
    private static final String DEMO_REVIEWS_EXCLUDE =
            "and r.reviewer_id not in (select id from app_user where is_demo = true) "
            + "and r.target_id not in (select id from app_user where is_demo = true)";

    @PersistenceContext
    private EntityManager em;

    private final ItemRepository itemRepository;

    public StatsService(ItemRepository itemRepository) {
        this.itemRepository = itemRepository;
    }

    // ---------- 后台概览（09 §3.1） ----------

    @Transactional(readOnly = true)
    public StatsDto.OverviewResponse overview() {
        return new StatsDto.OverviewResponse(
                scalar("select count(*) from campus_verification where status = 'PENDING'"),
                scalar("select count(*) from item where review_status = 'PENDING'"),
                scalar("select count(*) from rental_demand where status = 'PENDING'"),
                scalar("select count(*) from case_record where status in ('OPEN','PROCESSING')"),
                scalar("select count(*) from appeal where status = 'PENDING'"),
                scalar("select count(*) from trade_order "
                        + "where stage = 'PENDING_RESPONSE' and response_deadline_at < now()"),
                scalar("select count(*) from trade_order where created_at >= current_timestamp(6) - interval 24 hour"),
                scalar("select count(*) from item where review_status = 'APPROVED' "
                        + "and availability in ('AVAILABLE','OCCUPIED','RENTING_OUT')"));
    }

    // ---------- 转化漏斗（09 §3.2） ----------

    /**
     * 批次口径：统计期内发布商品为同一批次，关联其商品/会话/订单，观察截止为当前时间。
     * consultations = 批次商品上存在有效消息（VISIBLE）的 ITEM 会话数，同一会话不重复累计。
     */
    @Transactional(readOnly = true)
    public StatsDto.FunnelResponse funnel(LocalDate from, LocalDate to) {
        Instant fromTs = from.atStartOfDay(ZONE).toInstant();
        Instant toTs = to.plusDays(1).atStartOfDay(ZONE).toInstant();
        List<Long> itemIds = longList(
                "select id from item where created_at >= :fromTs and created_at < :toTs",
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long itemsInBatch = itemIds.size();
        long itemsApproved = itemIds.isEmpty() ? 0 : scalar(
                "select count(*) from item where id in (:ids) and review_status = 'APPROVED'",
                p -> p.setParameter("ids", itemIds));
        long consultations = itemIds.isEmpty() ? 0 : scalar(
                "select count(distinct c.id) from conversation c "
                        + "where c.kind = 'ITEM' and c.item_id in (:ids) "
                        + "and exists (select 1 from chat_message m "
                        + "where m.conversation_id = c.id and m.status = 'VISIBLE')",
                p -> p.setParameter("ids", itemIds));
        long ordersCreated = itemIds.isEmpty() ? 0 : scalar(
                "select count(*) from trade_order where item_id in (:ids)",
                p -> p.setParameter("ids", itemIds));
        long ordersAccepted = itemIds.isEmpty() ? 0 : scalar(
                "select count(*) from trade_order where item_id in (:ids) and accepted_at is not null",
                p -> p.setParameter("ids", itemIds));
        long handoversDone = itemIds.isEmpty() ? 0 : scalar(
                "select count(*) from trade_order where item_id in (:ids) and handover_at is not null",
                p -> p.setParameter("ids", itemIds));
        long completedSale = itemIds.isEmpty() ? 0 : scalar(
                "select count(*) from trade_order "
                        + "where item_id in (:ids) and stage = 'COMPLETED' and order_type = 'SALE'",
                p -> p.setParameter("ids", itemIds));
        long completedRental = itemIds.isEmpty() ? 0 : scalar(
                "select count(*) from trade_order "
                        + "where item_id in (:ids) and stage = 'COMPLETED' and order_type = 'RENTAL'",
                p -> p.setParameter("ids", itemIds));
        Map<String, Long> completed = new LinkedHashMap<>();
        completed.put("sale", completedSale);
        completed.put("rental", completedRental);
        return new StatsDto.FunnelResponse(
                new StatsDto.FunnelBatch(from.toString(), to.toString(), itemsInBatch),
                itemsInBatch, itemsApproved, consultations,
                ordersCreated, ordersAccepted, handoversDone, completed);
    }

    // ---------- 汇总统计（09 §3.3） ----------

    @Transactional(readOnly = true)
    public StatsDto.SummaryResponse summary(LocalDate from, LocalDate to, boolean includeDemo) {
        Instant fromTs = from.atStartOfDay(ZONE).toInstant();
        Instant toTs = to.plusDays(1).atStartOfDay(ZONE).toInstant();
        String demo = includeDemo ? "" : DEMO_EXCLUDE;

        // 平台用户：累计口径（不随区间变化），仅计学生账号，按演示开关过滤
        String demoUser = includeDemo ? "" : " and is_demo = false";
        long registeredUsers = scalar(
                "select count(*) from app_user where role = 'STUDENT'" + demoUser, q -> q);
        long verifiedUsers = scalar(
                "select count(*) from app_user where role = 'STUDENT' and auth_status = 'VERIFIED'" + demoUser,
                q -> q);

        // 订单：批次 = 统计期内创建的订单；完成按 completed_at 落在期内
        long created = scalar("select count(*) from trade_order o where o.created_at >= :fromTs "
                + "and o.created_at < :toTs " + demo, p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long completedSale = scalar("select count(*) from trade_order o where o.stage = 'COMPLETED' "
                + "and o.order_type = 'SALE' and o.completed_at >= :fromTs and o.completed_at < :toTs " + demo,
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long completedRental = scalar("select count(*) from trade_order o where o.stage = 'COMPLETED' "
                + "and o.order_type = 'RENTAL' and o.completed_at >= :fromTs and o.completed_at < :toTs " + demo,
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));

        // 出售成交货款：unit_price（不含押金与平台服务费）
        long saleAmountCents = scalar("select coalesce(sum(o.unit_price_cents), 0) from trade_order o "
                + "where o.order_type = 'SALE' and o.stage = 'COMPLETED' "
                + "and o.completed_at >= :fromTs and o.completed_at < :toTs " + demo,
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));

        // 租金：确认租金 = 约定租金（base_rent_cents）+ 双方确认调整（ADJUSTMENT 款项）
        Object[] rentRow = row("select coalesce(sum(r.rent_cents), 0), coalesce(sum(o.rent_days), 0) "
                + "from (" + rentSql(includeDemo) + ") r "
                + "join trade_order o on o.id = r.order_id",
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long rentAmountCents = rentRow == null ? 0 : ((Number) rentRow[0]).longValue();
        long rentDaysTotal = rentRow == null ? 0 : ((Number) rentRow[1]).longValue();
        Long avgDailyRentCents = rentDaysTotal == 0 ? null : rentAmountCents / rentDaysTotal;

        // 周转：商品上架（published_at）至其首次完成交易；sale 与 firstRental 分开
        Map<String, Long> cycleHours = cycleHours(fromTs, toTs, includeDemo);

        // 平台收支：service_ledger 的 INCOME / EXPENSE 合计（不把交易额记成平台收入）
        long income = scalar("select coalesce(sum(amount_cents), 0) from service_ledger "
                + "where direction = 'INCOME' and created_at >= :fromTs and created_at < :toTs",
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long expense = scalar("select coalesce(sum(amount_cents), 0) from service_ledger "
                + "where direction = 'EXPENSE' and created_at >= :fromTs and created_at < :toTs",
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));

        // 纠纷：批次 = 统计期内创建的订单，观察截止当前
        long disputeCount = scalar("select count(*) from trade_order o where o.created_at >= :fromTs "
                + "and o.created_at < :toTs and o.dispute_flag " + demo,
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        Double disputeRate = created == 0 ? null : (double) disputeCount / created;

        // 评价：已完成订单（completed_at 落在期内）收到的评价
        List<Object[]> reviewRows = rows("select r.score, count(*) from review r "
                + "join trade_order o on o.id = r.order_id "
                + "where o.stage = 'COMPLETED' and o.completed_at >= :fromTs and o.completed_at < :toTs "
                + (includeDemo ? "" : DEMO_REVIEWS_EXCLUDE)
                + "group by r.score",
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long reviewCount = 0;
        long reviewScoreSum = 0;
        Map<String, Long> distribution = new LinkedHashMap<>();
        for (int s = 1; s <= 5; s++) {
            distribution.put(String.valueOf(s), 0L);
        }
        for (Object[] r : reviewRows) {
            int score = ((Number) r[0]).intValue();
            long c = ((Number) r[1]).longValue();
            reviewCount += c;
            reviewScoreSum += (long) score * c;
            distribution.put(String.valueOf(score), c);
        }
        Double reviewAvg = reviewCount == 0 ? null : (double) reviewScoreSum / reviewCount;

        // AI 调用指标：10 模块写入 ai_task；采纳口径由 10 回写，当前计 0
        String demoAi = includeDemo ? ""
                : "and t.initiator_id not in (select id from app_user where is_demo = true)";
        long aiCalls = scalar("select count(*) from ai_task t where t.created_at >= :fromTs "
                + "and t.created_at < :toTs " + demoAi, p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long aiSucceeded = scalar("select count(*) from ai_task t where t.status = 'SUCCEEDED' "
                + "and t.created_at >= :fromTs and t.created_at < :toTs " + demoAi,
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long aiFailed = scalar("select count(*) from ai_task t where t.status = 'FAILED' "
                + "and t.created_at >= :fromTs and t.created_at < :toTs " + demoAi,
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long aiFinished = aiSucceeded + aiFailed;
        Double aiSuccessRate = aiFinished == 0 ? null : (double) aiSucceeded / aiFinished;
        Long aiAvgDurationMs = scalarOrNull("select avg(t.duration_ms) from ai_task t "
                + "where t.duration_ms is not null and t.created_at >= :fromTs and t.created_at < :toTs "
                + demoAi, p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));

        return new StatsDto.SummaryResponse(
                new StatsDto.SummaryPeriod(from.toString(), to.toString()),
                new StatsDto.SummaryUsers(registeredUsers, verifiedUsers),
                new StatsDto.SummaryOrders(created, completedSale, completedRental),
                new StatsDto.SummaryAmounts(saleAmountCents, rentAmountCents, avgDailyRentCents),
                new StatsDto.SummaryCycleHours(
                        cycleHours.get("sale"), cycleHours.get("firstRental")),
                new StatsDto.SummaryPlatform(income, expense, income - expense),
                new StatsDto.SummaryDisputes(disputeCount, disputeRate),
                new StatsDto.SummaryReviews(reviewCount, reviewAvg, distribution),
                new StatsDto.SummaryAi(aiCalls, aiSuccessRate, aiAvgDurationMs, 0));
    }

    /** 商品首次完成交易的上架→完成平均小时数（按订单类型分开）。 */
    private Map<String, Long> cycleHours(Instant fromTs, Instant toTs, boolean includeDemo) {
        String demo = includeDemo ? "" : DEMO_EXCLUDE;
        List<Object[]> list = rows(
                "select o.order_type, timestampdiff(microsecond, i.published_at, o.completed_at) / 3600000000.0 "
                        + "from trade_order o join item i on i.id = o.item_id "
                        + "where o.stage = 'COMPLETED' and i.published_at is not null "
                        + "and o.completed_at >= :fromTs and o.completed_at < :toTs " + demo + " "
                        + "and not exists (select 1 from trade_order o2 "
                        + "where o2.item_id = o.item_id and o2.stage = 'COMPLETED' "
                        + "and (o2.completed_at < o.completed_at "
                        + "or (o2.completed_at = o.completed_at and o2.id < o.id)))",
                p -> p.setParameter("fromTs", fromTs).setParameter("toTs", toTs));
        long saleSum = 0, saleN = 0, rentalSum = 0, rentalN = 0;
        for (Object[] r : list) {
            long hours = ((Number) r[1]).longValue();
            if ("SALE".equals(r[0])) {
                saleSum += hours;
                saleN++;
            } else {
                rentalSum += hours;
                rentalN++;
            }
        }
        Map<String, Long> result = new LinkedHashMap<>();
        if (saleN > 0) {
            result.put("sale", saleSum / saleN);
        }
        if (rentalN > 0) {
            result.put("firstRental", rentalSum / rentalN);
        }
        return result;
    }

    // ---------- 单件资产周转（09 §3.4） ----------

    @Transactional(readOnly = true)
    public StatsDto.ItemLifecycleResponse itemLifecycle(long itemId) {
        if (itemRepository.findById(itemId).isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        List<Object[]> rentalRows = rows(
                "select o.order_no, o.rent_days, "
                        + "o.base_rent_cents + (select coalesce(sum(f.amount_cents), 0) "
                        + "from fund_record f where f.order_id = o.id and f.fund_type = 'ADJUSTMENT'), "
                        + "o.completed_at "
                        + "from trade_order o "
                        + "where o.item_id = :itemId and o.order_type = 'RENTAL' and o.stage = 'COMPLETED' "
                        + "order by o.completed_at, o.id",
                p -> p.setParameter("itemId", itemId));
        List<StatsDto.LifecycleRental> rentals = new ArrayList<>();
        long totalRentDays = 0, totalRentCents = 0;
        for (Object[] r : rentalRows) {
            long rentDays = ((Number) r[1]).longValue();
            long rentCents = ((Number) r[2]).longValue();
            totalRentDays += rentDays;
            totalRentCents += rentCents;
            rentals.add(new StatsDto.LifecycleRental(String.valueOf(r[0]), rentDays, rentCents,
                    fromUtc((LocalDateTime) r[3])));
        }
        Object[] saleRow = row(
                "select order_no, unit_price_cents, completed_at from trade_order "
                        + "where item_id = :itemId and order_type = 'SALE' and stage = 'COMPLETED' "
                        + "order by completed_at, id limit 1",
                p -> p.setParameter("itemId", itemId));
        StatsDto.LifecycleSale sale = null;
        if (saleRow != null) {
            sale = new StatsDto.LifecycleSale(String.valueOf(saleRow[0]),
                    ((Number) saleRow[1]).longValue(), fromUtc((LocalDateTime) saleRow[2]));
        }
        long lifecycleTotal = totalRentCents + (sale == null ? 0 : sale.amountCents());
        return new StatsDto.ItemLifecycleResponse(String.valueOf(itemId), rentals, sale,
                totalRentDays, totalRentCents, lifecycleTotal);
    }

    /** 确认租金按订单展开（09 §3.3 口径）：约定租金 + 双方确认调整。 */
    private String rentSql(boolean includeDemo) {
        return "select o.id as order_id, o.base_rent_cents + ("
                + "select coalesce(sum(f.amount_cents), 0) from fund_record f "
                + "where f.order_id = o.id and f.fund_type = 'ADJUSTMENT') as rent_cents "
                + "from trade_order o "
                + "where o.order_type = 'RENTAL' and o.stage = 'COMPLETED' "
                + "and o.completed_at >= :fromTs and o.completed_at < :toTs "
                + (includeDemo ? "" : DEMO_EXCLUDE);
    }

    // ---------- SQL 工具 ----------

    private interface ParamBinder {
        Query bind(Query query);
    }

    private long scalar(String sql, ParamBinder binder) {
        Object[] r = row(sql, binder);
        return r == null || r[0] == null ? 0L : ((Number) r[0]).longValue();
    }

    private long scalar(String sql) {
        return scalar(sql, q -> q);
    }

    private Long scalarOrNull(String sql, ParamBinder binder) {
        Object[] r = row(sql, binder);
        return r == null || r[0] == null ? null : ((Number) r[0]).longValue();
    }

    private Object[] row(String sql, ParamBinder binder) {
        return rows(sql, binder).stream().findFirst().orElse(null);
    }

    private List<Object[]> rows(String sql, ParamBinder binder) {
        Query query = em.createNativeQuery(sql);
        binder.bind(query);
        List<?> list = query.getResultList();
        List<Object[]> result = new ArrayList<>();
        for (Object o : list) {
            // 多列返回 Object[]，单列返回标量
            result.add(o instanceof Object[] arr ? arr : new Object[]{o});
        }
        return result;
    }

    private List<Long> longList(String sql, ParamBinder binder) {
        Query query = em.createNativeQuery(sql);
        binder.bind(query);
        return query.getResultList().stream().map(o -> ((Number) o).longValue()).toList();
    }
}
