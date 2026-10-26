package com.educycle.infrastructure.ratelimit;

import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** 内存令牌桶限流（00-overview §5.3）：单实例，丢失不影响正确性。 */
@Service
public class RateLimiter {

    private final EduCycleProperties props;
    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter(EduCycleProperties props) {
        this.props = props;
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
        evictIfTooMany();
        TokenBucket bucket = buckets.computeIfAbsent(scenario.name() + ":" + key,
                k -> new TokenBucket(capacity, scenario.windowMillis()));
        if (!bucket.tryAcquire()) {
            throw new BizException(ErrorCode.RATE_LIMITED, "操作过于频繁，请稍后再试");
        }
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

    /** 连续补充的令牌桶：窗口内最多 capacity 次。 */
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
