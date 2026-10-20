package com.educycle.infrastructure.ratelimit;

import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.stereotype.Service;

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

    /** 校验限流；超限抛 RATE_LIMITED。key 为场景键（IP 或 userId 等）。 */
    public void check(RateLimitScenario scenario, String key) {
        evictStaleIfTooMany();
        TokenBucket bucket = buckets.computeIfAbsent(scenario.name() + ":" + key,
                k -> new TokenBucket(scenario.capacity(props), scenario.windowMillis()));
        if (!bucket.tryAcquire()) {
            throw new BizException(ErrorCode.RATE_LIMITED, "操作过于频繁，请稍后再试");
        }
    }

    /** 条目过多时清理 1 小时未活跃的桶（辅助措施，不影响正确性）。 */
    private void evictStaleIfTooMany() {
        if (buckets.size() < 10_000) {
            return;
        }
        long staleBefore = System.nanoTime() - TimeUnit.HOURS.toNanos(1);
        buckets.entrySet().removeIf(e -> e.getValue().lastAccessBefore(staleBefore));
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
    }
}
