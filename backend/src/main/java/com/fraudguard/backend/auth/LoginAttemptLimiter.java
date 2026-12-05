package com.fraudguard.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class LoginAttemptLimiter {

    private final int maxAttempts;
    private final Duration window;
    private final Clock clock;
    private final ConcurrentMap<String, AttemptWindow> windows = new ConcurrentHashMap<>();

    public LoginAttemptLimiter(
            @Value("${app.auth.login-rate-limit.max-attempts:5}") int maxAttempts,
            @Value("${app.auth.login-rate-limit.window:15m}") Duration window,
            Clock clock) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        if (window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window must be positive");
        }
        this.maxAttempts = maxAttempts;
        this.window = window;
        this.clock = clock;
    }

    public long retryAfterSeconds(String username) {
        Instant now = clock.instant();
        evictExpired(now);
        AttemptWindow current = windows.get(canonicalUsername(username));
        if (current == null || current.failures() < maxAttempts) {
            return 0;
        }
        long remainingMillis = Duration.between(now, current.startedAt().plus(window)).toMillis();
        return Math.max(1, (remainingMillis + 999) / 1000);
    }

    public void recordFailure(String username) {
        Instant now = clock.instant();
        evictExpired(now);
        windows.compute(canonicalUsername(username), (key, current) -> {
            if (current == null || isExpired(current, now)) {
                return new AttemptWindow(now, 1);
            }
            return new AttemptWindow(current.startedAt(), current.failures() + 1);
        });
    }

    public void reset(String username) {
        windows.remove(canonicalUsername(username));
    }

    @Scheduled(fixedDelayString = "${app.auth.login-rate-limit.cleanup-interval-ms:60000}")
    public void evictExpiredEntries() {
        evictExpired(clock.instant());
    }

    int trackedUsernameCount() {
        return windows.size();
    }

    private void evictExpired(Instant now) {
        windows.forEach((username, attemptWindow) -> {
            if (isExpired(attemptWindow, now)) {
                windows.remove(username, attemptWindow);
            }
        });
    }

    private boolean isExpired(AttemptWindow attemptWindow, Instant now) {
        return !now.isBefore(attemptWindow.startedAt().plus(window));
    }

    private static String canonicalUsername(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    private record AttemptWindow(Instant startedAt, int failures) {}
}
