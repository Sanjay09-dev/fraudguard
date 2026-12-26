package com.fraudguard.backend.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;

@Component
public class LoginAttemptLimiter {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptLimiter.class);
    private static final String USER_KEY_PREFIX = "login:rl:user:";
    private static final String IP_KEY_PREFIX = "login:rl:ip:";

    // Atomically increment the counter and set the expiration only on first hit.
    private static final DefaultRedisScript<Long> INCR_WITH_TTL_SCRIPT = new DefaultRedisScript<>(
            "local count = redis.call('INCR', KEYS[1]); " +
            "if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]); end; " +
            "return count;",
            Long.class);

    private final int maxAttempts;
    private final int ipMaxAttempts;
    private final Duration window;
    private final Clock clock;
    private final StringRedisTemplate redis;
    private final boolean redisEnabled;

    // In-memory fallback used when Redis is disabled (unit tests) or temporarily unreachable.
    // Trade-off: fails safe to per-instance throttling rather than returning HTTP 500 or disabling limits.
    private final ConcurrentMap<String, AttemptWindow> windows = new ConcurrentHashMap<>();

    @Autowired
    public LoginAttemptLimiter(
            @Value("${app.auth.login-rate-limit.max-attempts:5}") int maxAttempts,
            @Value("${app.auth.login-rate-limit.ip-max-attempts:20}") int ipMaxAttempts,
            @Value("${app.auth.login-rate-limit.window:15m}") Duration window,
            @Value("${app.auth.login-rate-limit.redis-enabled:true}") boolean redisEnabled,
            Clock clock,
            @Autowired(required = false) StringRedisTemplate redis) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        if (ipMaxAttempts < 1) {
            throw new IllegalArgumentException("ipMaxAttempts must be positive");
        }
        if (window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window must be positive");
        }
        this.maxAttempts = maxAttempts;
        this.ipMaxAttempts = ipMaxAttempts;
        this.window = window;
        this.clock = clock;
        this.redis = redis;
        this.redisEnabled = redisEnabled && redis != null;
    }

    public LoginAttemptLimiter(int maxAttempts, Duration window, Clock clock) {
        this(maxAttempts, maxAttempts * 4, window, false, clock, null);
    }

    public long retryAfterSeconds(String username) {
        return retryAfterForKey(userKey(username), maxAttempts);
    }

    public long retryAfterSeconds(String username, String clientIp) {
        long userRetry = retryAfterForKey(userKey(username), maxAttempts);
        long ipRetry = (clientIp == null || clientIp.isBlank())
                ? 0
                : retryAfterForKey(ipKey(clientIp), ipMaxAttempts);
        return Math.max(userRetry, ipRetry);
    }

    public void recordFailure(String username) {
        recordFailureForKey(userKey(username));
    }

    public void recordFailure(String username, String clientIp) {
        recordFailureForKey(userKey(username));
        if (clientIp != null && !clientIp.isBlank()) {
            recordFailureForKey(ipKey(clientIp));
        }
    }

    public void reset(String username) {
        String key = userKey(username);
        if (redisEnabled) {
            try {
                redis.delete(key);
            } catch (RuntimeException ex) {
                log.warn("Redis unavailable while resetting login counter; falling back to local map: {}",
                        ex.getMessage());
            }
        }
        windows.remove(key);
    }

    @Scheduled(fixedDelayString = "${app.auth.login-rate-limit.cleanup-interval-ms:60000}")
    public void evictExpiredEntries() {
        evictExpired(clock.instant());
    }

    int trackedUsernameCount() {
        return windows.size();
    }

    private long retryAfterForKey(String key, int limit) {
        if (redisEnabled) {
            try {
                String raw = redis.opsForValue().get(key);
                if (raw == null) {
                    return 0;
                }
                long count = Long.parseLong(raw);
                if (count < limit) {
                    return 0;
                }
                Long ttlMillis = redis.getExpire(key, TimeUnit.MILLISECONDS);
                if (ttlMillis == null || ttlMillis <= 0) {
                    return 0;
                }
                return Math.max(1, (ttlMillis + 999) / 1000);
            } catch (RuntimeException ex) {
                log.warn("Redis unavailable while reading login counter; falling back to local map: {}",
                        ex.getMessage());
            }
        }
        return retryAfterLocal(key, limit);
    }

    private void recordFailureForKey(String key) {
        if (redisEnabled) {
            try {
                String ttlMillis = Long.toString(window.toMillis());
                redis.execute(INCR_WITH_TTL_SCRIPT, List.of(key), ttlMillis);
                return;
            } catch (RuntimeException ex) {
                log.warn("Redis unavailable while recording login failure; falling back to local map: {}",
                        ex.getMessage());
            }
        }
        recordFailureLocal(key);
    }

    private long retryAfterLocal(String key, int limit) {
        Instant now = clock.instant();
        evictExpired(now);
        AttemptWindow current = windows.get(key);
        if (current == null || current.failures() < limit) {
            return 0;
        }
        long remainingMillis = Duration.between(now, current.startedAt().plus(window)).toMillis();
        return Math.max(1, (remainingMillis + 999) / 1000);
    }

    private void recordFailureLocal(String key) {
        Instant now = clock.instant();
        evictExpired(now);
        windows.compute(key, (k, current) -> {
            if (current == null || isExpired(current, now)) {
                return new AttemptWindow(now, 1);
            }
            return new AttemptWindow(current.startedAt(), current.failures() + 1);
        });
    }

    private void evictExpired(Instant now) {
        windows.forEach((key, attemptWindow) -> {
            if (isExpired(attemptWindow, now)) {
                windows.remove(key, attemptWindow);
            }
        });
    }

    private boolean isExpired(AttemptWindow attemptWindow, Instant now) {
        return !now.isBefore(attemptWindow.startedAt().plus(window));
    }

    private static String userKey(String username) {
        return USER_KEY_PREFIX + username.toLowerCase(Locale.ROOT);
    }

    private static String ipKey(String clientIp) {
        return IP_KEY_PREFIX + clientIp.strip();
    }

    private record AttemptWindow(Instant startedAt, int failures) {}
}
