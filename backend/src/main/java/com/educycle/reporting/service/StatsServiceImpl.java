package com.educycle.reporting.service;

import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.reporting.dto.StatsDto;
import com.educycle.reporting.repository.StatsMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.educycle.infrastructure.persistence.DatabaseTime.fromUtc;

/** {@link StatsService} 的默认实现。数据库按指标聚合，这里组装展示口径和空样本结果。 */
@Service("statsService")
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class StatsServiceImpl implements StatsService {

    private final StatsMapper stats;
    private final ItemRepository itemRepository;

    @Override
    public StatsDto.OverviewResponse overview() {
        return stats.overview();
    }

    @Override
    public StatsDto.FunnelResponse funnel(LocalDate from, LocalDate to) {
        var data = stats.funnel(from.atStartOfDay(ZONE).toInstant(), to.plusDays(1).atStartOfDay(ZONE).toInstant());
        Map<String, Long> completed = new LinkedHashMap<>();
        completed.put("sale", data.completedSale());
        completed.put("rental", data.completedRental());
        return new StatsDto.FunnelResponse(new StatsDto.FunnelBatch(from.toString(), to.toString(), data.items()),
                data.items(), data.approved(), data.consultations(), data.ordersCreated(), data.ordersAccepted(),
                data.handoversDone(), completed);
    }

    @Override
    public StatsDto.SummaryResponse summary(LocalDate from, LocalDate to, boolean includeDemo) {
        var period = new StatsMapper.Period(from.atStartOfDay(ZONE).toInstant(),
                to.plusDays(1).atStartOfDay(ZONE).toInstant(), includeDemo);
        var users = stats.users(includeDemo);
        var created = stats.created(period);
        var completed = stats.completions(period);
        var rent = stats.rent(period);
        var platform = stats.platform(period);
        var ai = stats.ai(period);
        long finished = ai.succeeded() + ai.failed();
        return new StatsDto.SummaryResponse(
                new StatsDto.SummaryPeriod(from.toString(), to.toString()),
                new StatsDto.SummaryUsers(users.registered(), users.verified()),
                new StatsDto.SummaryOrders(created.orders(), completed.sales(), completed.rentals()),
                new StatsDto.SummaryAmounts(completed.saleCents(), rent.cents(),
                        rent.days() == 0 ? null : rent.cents() / rent.days()),
                cycleHours(stats.cycles(period)),
                new StatsDto.SummaryPlatform(platform.income(), platform.expense(), platform.income() - platform.expense()),
                new StatsDto.SummaryDisputes(created.disputed(),
                        created.orders() == 0 ? null : (double) created.disputed() / created.orders()),
                reviews(stats.scores(period)),
                new StatsDto.SummaryAi(ai.calls(), finished == 0 ? null : (double) ai.succeeded() / finished,
                        ai.avgDuration() == null ? null : ai.avgDuration().longValue(), 0));
    }

    private static StatsDto.SummaryReviews reviews(List<StatsMapper.Score> scores) {
        Map<String, Long> distribution = new LinkedHashMap<>();
        for (int score = 1; score <= 5; score++) {
            distribution.put(String.valueOf(score), 0L);
        }
        long count = 0, sum = 0;
        for (var row : scores) {
            count += row.quantity();
            sum += row.score() * row.quantity();
            distribution.put(String.valueOf(row.score()), row.quantity());
        }
        return new StatsDto.SummaryReviews(count, count == 0 ? null : (double) sum / count, distribution);
    }

    /** 与历史口径一致：每笔周转时长先取整数小时，再计算均值。 */
    private static StatsDto.SummaryCycleHours cycleHours(List<StatsMapper.Cycle> cycles) {
        long saleHours = 0, sales = 0, rentalHours = 0, rentals = 0;
        for (var row : cycles) {
            if ("SALE".equals(row.orderType())) {
                saleHours += row.hours().longValue();
                sales++;
            } else {
                rentalHours += row.hours().longValue();
                rentals++;
            }
        }
        return new StatsDto.SummaryCycleHours(sales == 0 ? null : saleHours / sales,
                rentals == 0 ? null : rentalHours / rentals);
    }

    @Override
    public StatsDto.ItemLifecycleResponse itemLifecycle(long itemId) {
        if (itemRepository.findById(itemId).isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        var rentals = stats.itemRentals(itemId).stream()
                .map(row -> new StatsDto.LifecycleRental(row.orderNo(), row.rentDays(), row.rentCents(),
                        fromUtc(row.completedAt())))
                .toList();
        var firstSale = stats.firstSale(itemId);
        var sale = firstSale == null ? null : new StatsDto.LifecycleSale(firstSale.orderNo(),
                firstSale.amountCents(), fromUtc(firstSale.completedAt()));
        long days = rentals.stream().mapToLong(StatsDto.LifecycleRental::rentDays).sum();
        long cents = rentals.stream().mapToLong(StatsDto.LifecycleRental::rentCents).sum();
        return new StatsDto.ItemLifecycleResponse(String.valueOf(itemId), rentals, sale,
                days, cents, cents + (sale == null ? 0 : sale.amountCents()));
    }
}
