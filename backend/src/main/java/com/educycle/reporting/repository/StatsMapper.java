package com.educycle.reporting.repository;

import com.educycle.reporting.dto.StatsDto;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

/** 运营统计的只读查询。时间窗左闭右开；每个指标的统计口径在对应 XML 中可见。 */
@Mapper
public interface StatsMapper {

    record Period(Instant fromTs, Instant toTs, boolean includeDemo) {}
    record Funnel(long items, long approved, long consultations, long ordersCreated, long ordersAccepted,
                  long handoversDone, long completedSale, long completedRental) {}
    record Users(long registered, long verified) {}
    record Created(long orders, long disputed) {}
    record Completions(long sales, long rentals, long saleCents) {}
    record Rent(long cents, long days) {}
    record Platform(long income, long expense) {}
    record Score(int score, long quantity) {}
    record Ai(long calls, long succeeded, long failed, BigDecimal avgDuration) {}
    record Cycle(String orderType, BigDecimal hours) {}
    record Rental(String orderNo, long rentDays, long rentCents, LocalDateTime completedAt) {}
    record Sale(String orderNo, long amountCents, LocalDateTime completedAt) {}

    StatsDto.OverviewResponse overview();

    Funnel funnel(@Param("fromTs") Instant fromTs, @Param("toTs") Instant toTs);

    Users users(@Param("includeDemo") boolean includeDemo);

    Created created(Period period);

    Completions completions(Period period);

    Rent rent(Period period);

    Platform platform(Period period);

    List<Score> scores(Period period);

    Ai ai(Period period);

    List<Cycle> cycles(Period period);

    List<Rental> itemRentals(@Param("itemId") long itemId);

    Sale firstSale(@Param("itemId") long itemId);
}
