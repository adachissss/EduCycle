package com.educycle.infrastructure.ratelimit;

import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/** 令牌桶限流行为（00-overview §5.3）。 */
class RateLimiterTest {

    private final RateLimiter limiter;

    RateLimiterTest() {
        EduCycleProperties props = new EduCycleProperties();
        props.getRateLimit().setRegisterPerHour(3);
        limiter = new RateLimiter(props, mock(StringRedisTemplate.class));
    }

    @Test
    void allowsUpToCapacityThenRejects() {
        // REGISTER：3 次/小时
        for (int i = 0; i < 3; i++) {
            limiter.check(RateLimitScenario.REGISTER, "1.2.3.4");
        }
        BizException ex = assertThrows(BizException.class,
                () -> limiter.check(RateLimitScenario.REGISTER, "1.2.3.4"));
        org.junit.jupiter.api.Assertions.assertEquals(
                com.educycle.infrastructure.error.ErrorCode.RATE_LIMITED, ex.errorCode());
    }

    @Test
    void keysAreIndependent() {
        for (int i = 0; i < 3; i++) {
            limiter.check(RateLimitScenario.REGISTER, "ip-a");
        }
        assertThrows(BizException.class, () -> limiter.check(RateLimitScenario.REGISTER, "ip-a"));
        assertDoesNotThrow(() -> limiter.check(RateLimitScenario.REGISTER, "ip-b"));
    }

    @Test
    void scenariosAreIndependent() {
        for (int i = 0; i < 3; i++) {
            limiter.check(RateLimitScenario.REGISTER, "5.6.7.8");
        }
        assertThrows(BizException.class, () -> limiter.check(RateLimitScenario.REGISTER, "5.6.7.8"));
        assertDoesNotThrow(() -> limiter.check(RateLimitScenario.LOGIN, "5.6.7.8"));
    }
}
