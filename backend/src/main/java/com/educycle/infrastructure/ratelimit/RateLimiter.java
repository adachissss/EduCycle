package com.educycle.infrastructure.ratelimit;

import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.config.EduCycleProperties.RateLimit.MessageStore;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** 令牌桶限流。消息发送可使用 Redis 共享桶。 */
@Service
public class RateLimiter {

    private static final RedisScript<Long> ACQUIRE_MESSAGE_TOKEN =
            RedisScript.of(new ClassPathResource("redis/acquire-message-token.lua"), Long.class);

    private final EduCycleProperties props;
    private final StringRedisTemplate redis;
    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter(EduCycleProperties props, StringRedisTemplate redis) {
        this.props = props;
        this.redis = redis;
    }

    /** 校验限流；超限抛 RATE_LIMITED。key 为场景键（账号/账号+客户端等）。总开关关闭或容量 ≤ 0 视为不限流。 */
    public void check(RateLimitScenario scenario, String key) {
        if (!props.getRateLimit().isEnabled()) {
            return;
        }
        int capacity = scenario.capacity(props);
        if (capacity <= 0) {
            return;
        }
        long windowMillis = scenario.windowMillis();
        boolean acquired = scenario == RateLimitScenario.MESSAGE_SEND
                && props.getRateLimit().getMessageStore() == MessageStore.REDIS
                ? acquireMessageToken(key, capacity, windowMillis)
                : acquireLocalToken(scenario.name() + ":" + key, capacity, windowMillis);
        if (!acquired) {
            throw new BizException(ErrorCode.RATE_LIMITED, "操作过于频繁，请稍后再试");
        }
    }

    private boolean acquireMessageToken(String userId, int capacity, long windowMillis) {
        Long result = redis.execute(ACQUIRE_MESSAGE_TOKEN, List.of("educycle:rate-limit:message-send:" + userId),
                Integer.toString(capacity), Long.toString(windowMillis));
        return Long.valueOf(1L).equals(result);
    }

    private boolean acquireLocalToken(String key, int capacity, long windowMillis) {
        evictIfTooMany();
        return buckets.computeIfAbsent(key, k -> new TokenBucket(capacity, windowMillis)).tryAcquire();
    }

    /**
     * 桶条目上限保护：超过 5000 先清 1 小时未活跃桶，仍超限则按最近访问淘汰至上限一半，
     * 防止伪造 X-Forwarded-For 等场景让 map 无界增长（被淘汰仅导致该 key 限流计数重置，不影响正确性）。
     */
    private void evictIfTooMany() {
        if (buckets.size() < 5_000) {
            return;
        }
        long staleBefore = System.nanoTime() - TimeUnit.HOURS.toNanos(1);
        buckets.entrySet().removeIf(e -> e.getValue().lastAccessBefore(staleBefore));
        if (buckets.size() >= 5_000) {
            buckets.entrySet().stream()
                    .sorted((a, b) -> Long.compare(a.getValue().lastAccess(), b.getValue().lastAccess()))
                    .limit(buckets.size() - 2_500)
                    .map(Map.Entry::getKey)
                    .toList()
                    .forEach(buckets::remove);
        }
    }

    /** 连续补充的令牌桶，突发容量为 capacity。 */
    static final class TokenBucket {
        private final double capacity;
        private final double refillPerNanos;
        private double tokens;
        private long lastRefillNanos = System.nanoTime();
        private long lastAccessNanos = System.nanoTime();

        TokenBucket(int capacity, long windowMillis) {
            this.capacity = capacity;
            this.tokens = capacity;
            this.refillPerNanos = capacity / (double) TimeUnit.MILLISECONDS.toNanos(windowMillis);
        }

        synchronized boolean tryAcquire() {
            lastAccessNanos = System.nanoTime();
            long now = System.nanoTime();
            tokens = Math.min(capacity, tokens + (now - lastRefillNanos) * refillPerNanos);
            lastRefillNanos = now;
            if (tokens >= 1.0) {
                tokens -= 1.0;
                return true;
            }
            return false;
        }

        synchronized boolean lastAccessBefore(long nanos) {
            return lastAccessNanos < nanos;
        }

        synchronized long lastAccess() {
            return lastAccessNanos;
        }
    }
}
