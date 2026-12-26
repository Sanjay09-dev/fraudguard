package com.fraudguard.backend.auth;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptLimiterTest {

    @Test
    void locksAfterConfiguredFailuresAndMatchesUsernameCaseInsensitively() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(5, Duration.ofMinutes(15), clock);

        for (int attempt = 0; attempt < 5; attempt++) {
            limiter.recordFailure("Analyst");
        }

        assertThat(limiter.retryAfterSeconds("ANALYST")).isGreaterThan(0);
    }

    @Test
    void successfulLoginResetClearsTheFailureWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(5, Duration.ofMinutes(15), clock);
        for (int attempt = 0; attempt < 5; attempt++) {
            limiter.recordFailure("analyst");
        }

        limiter.reset("analyst");

        assertThat(limiter.retryAfterSeconds("analyst")).isZero();
        for (int attempt = 0; attempt < 4; attempt++) {
            limiter.recordFailure("analyst");
        }
        assertThat(limiter.retryAfterSeconds("analyst")).isZero();
    }

    @Test
    void lockExpiresAtTheEndOfItsWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(2, Duration.ofMinutes(15), clock);
        limiter.recordFailure("analyst");
        limiter.recordFailure("analyst");

        clock.advance(Duration.ofMinutes(15));

        assertThat(limiter.retryAfterSeconds("analyst")).isZero();
        assertThat(limiter.trackedUsernameCount()).isZero();
    }

    @Test
    void scheduledEvictionRemovesExpiredUsernames() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(5, Duration.ofMinutes(15), clock);
        limiter.recordFailure("first");
        limiter.recordFailure("second");
        clock.advance(Duration.ofMinutes(15));

        limiter.evictExpiredEntries();

        assertThat(limiter.trackedUsernameCount()).isZero();
    }

    @Test
    void ipLimitBlocksAcrossDifferentUsernamesAndResetsIndependently() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(5, 3, Duration.ofMinutes(15), false, clock, null);

        limiter.recordFailure("user1", "203.0.113.10");
        limiter.recordFailure("user2", "203.0.113.10");
        limiter.recordFailure("user3", "203.0.113.10");

        assertThat(limiter.retryAfterSeconds("other-user", "203.0.113.10")).isGreaterThan(0);
        assertThat(limiter.retryAfterSeconds("other-user", "203.0.113.99")).isZero();

        limiter.reset("user1");
        assertThat(limiter.retryAfterSeconds("user1", "203.0.113.10")).isGreaterThan(0);
    }

    @Test
    void fallsBackToInMemoryWhenRedisThrows() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        org.springframework.data.redis.core.StringRedisTemplate brokenRedis =
                org.mockito.Mockito.mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        org.mockito.Mockito.when(brokenRedis.execute(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new RuntimeException("redis down"));
        org.mockito.Mockito.when(brokenRedis.opsForValue())
                .thenThrow(new RuntimeException("redis down"));

        LoginAttemptLimiter limiter = new LoginAttemptLimiter(2, 10, Duration.ofMinutes(15), true, clock, brokenRedis);
        limiter.recordFailure("analyst", "10.0.0.1");
        limiter.recordFailure("analyst", "10.0.0.1");

        assertThat(limiter.retryAfterSeconds("analyst", "10.0.0.1")).isGreaterThan(0);
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant current) {
            this.current = current;
        }

        void advance(Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
