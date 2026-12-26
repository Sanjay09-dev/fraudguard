package com.fraudguard.backend.auth;

import com.fraudguard.backend.user.User;
import com.fraudguard.backend.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

@Service
public class RefreshTokenService {

    public static final String COOKIE_NAME = "fraudguard_refresh";
    public static final String CSRF_HEADER = "X-FraudGuard-CSRF";
    private static final String COOKIE_PATH = "/api/auth";

    public record Issued(String rawToken, ResponseCookie cookie) {}
    public record Rotated(User user, ResponseCookie cookie) {}

    private final RefreshTokenRepository tokens;
    private final UserRepository users;
    private final Duration ttl;
    private final boolean cookieSecure;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(RefreshTokenRepository tokens,
                               UserRepository users,
                               @Value("${app.auth.refresh-token-ttl:7d}") Duration ttl,
                               @Value("${app.auth.cookie-secure:false}") boolean cookieSecure,
                               Clock clock) {
        this.tokens = tokens;
        this.users = users;
        this.ttl = ttl;
        this.cookieSecure = cookieSecure;
        this.clock = clock;
    }

    @Transactional
    public Issued issue(Long userId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = clock.instant().plus(ttl);
        tokens.save(new RefreshToken(userId, sha256(raw), expiresAt));
        return new Issued(raw, buildCookie(raw, ttl));
    }

    @Transactional
    public Optional<Rotated> rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Optional<RefreshToken> found = tokens.findByTokenHash(sha256(rawToken));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        RefreshToken existing = found.get();
        if (existing.isRevoked() || !existing.getExpiresAt().isAfter(now)) {
            return Optional.empty();
        }
        existing.revoke(now);
        Optional<User> user = users.findById(existing.getUserId());
        if (user.isEmpty()) {
            return Optional.empty();
        }
        Issued next = issue(existing.getUserId());
        return Optional.of(new Rotated(user.get(), next.cookie()));
    }

    @Transactional
    public ResponseCookie revoke(String rawToken) {
        if (rawToken != null && !rawToken.isBlank()) {
            tokens.findByTokenHash(sha256(rawToken)).ifPresent(token -> {
                if (!token.isRevoked()) {
                    token.revoke(clock.instant());
                }
            });
        }
        return clearCookie();
    }

    public ResponseCookie clearCookie() {
        return buildCookie("", Duration.ZERO);
    }

    private ResponseCookie buildCookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path(COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
