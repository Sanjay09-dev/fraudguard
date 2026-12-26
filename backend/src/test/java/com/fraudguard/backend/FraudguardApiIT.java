package com.fraudguard.backend;

import com.fraudguard.backend.account.Account;
import com.fraudguard.backend.account.AccountRepository;
import com.fraudguard.backend.auth.JwtService;
import com.fraudguard.backend.user.Role;
import com.fraudguard.backend.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("it")
class FraudguardApiIT {

    private static final String PASSWORD = "Test@12345";
    private static final ParameterizedTypeReference<Map<String, Object>> OBJECT = new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {};

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private AccountRepository accounts;

    @Autowired
    private JwtService jwt;

    private RestClient http;

    @BeforeEach
    void createClient() {
        http = RestClient.builder()
                .baseUrl("http://127.0.0.1:" + port)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> { })   // let the tests inspect 4xx
                .build();
    }

    // ---------- helpers ----------

    private <T> ResponseEntity<T> call(HttpMethod method, String path, String token, String key,
                                       Object body, ParameterizedTypeReference<T> type) {
        RestClient.RequestBodySpec request = http.method(method).uri(path);
        if (token != null) request = request.header("Authorization", "Bearer " + token);
        if (key != null) request = request.header("Idempotency-Key", key);
        if (body != null) request = request.contentType(MediaType.APPLICATION_JSON).body(body);
        return request.retrieve().toEntity(type);
    }

    private static int status(ResponseEntity<?> response) {
        return response.getStatusCode().value();
    }

    private static long id(Map<String, Object> body) {
        return ((Number) body.get("id")).longValue();
    }

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private String registerAndLogin() {
        String username = "it" + unique();
        Map<String, Object> user = Map.of("username", username, "email", username + "@example.com", "password", PASSWORD);
        assertThat(status(call(HttpMethod.POST, "/api/auth/register", null, null, user, OBJECT))).isEqualTo(201);

        ResponseEntity<Map<String, Object>> login = call(HttpMethod.POST, "/api/auth/login", null, null,
                Map.of("username", username, "password", PASSWORD), OBJECT);
        assertThat(status(login)).isEqualTo(200);
        return (String) login.getBody().get("token");
    }

    private long newAccount() {
        return accounts.save(new Account("IT" + unique(), "Integration Test", "IN")).getId();
    }

    private Map<String, Object> payment(long accountId, String amount, String country, String device) {
        return Map.of("accountId", accountId, "merchant", "IT Shop", "amount", new BigDecimal(amount),
                "currency", "INR", "country", country, "deviceId", device);
    }

    private ResponseEntity<Map<String, Object>> pay(String token, String key, Map<String, Object> body) {
        return call(HttpMethod.POST, "/api/transactions", token, key, body, OBJECT);
    }

    private Optional<Map<String, Object>> findAlert(String token, String alertStatus, long transactionId) {
        ResponseEntity<List<Map<String, Object>>> response = call(HttpMethod.GET,
                "/api/alerts?status=" + alertStatus + "&size=100", token, null, null, LIST);
        return response.getBody().stream()
                .filter(a -> a.get("transaction") instanceof Map<?, ?> t
                        && ((Number) t.get("id")).longValue() == transactionId)
                .findFirst();
    }

    // ---------- tests ----------

    @Test
    void registrationAndLoginWork() {
        String username = "it" + unique();
        Map<String, Object> user = Map.of("username", username, "email", username + "@example.com", "password", PASSWORD);

        ResponseEntity<Map<String, Object>> created = call(HttpMethod.POST, "/api/auth/register", null, null, user, OBJECT);
        assertThat(status(created)).isEqualTo(201);
        assertThat(created.getBody()).containsEntry("username", username).containsEntry("role", "ANALYST");
        assertThat(created.getBody()).doesNotContainKey("password").doesNotContainKey("passwordHash");

        assertThat(status(call(HttpMethod.POST, "/api/auth/register", null, null, user, OBJECT))).isEqualTo(409);

        assertThat(status(call(HttpMethod.POST, "/api/auth/login", null, null,
                Map.of("username", username, "password", "wrong-password"), OBJECT))).isEqualTo(401);

        ResponseEntity<Map<String, Object>> login = call(HttpMethod.POST, "/api/auth/login", null, null,
                Map.of("username", username, "password", PASSWORD), OBJECT);
        assertThat(status(login)).isEqualTo(200);
        assertThat((String) login.getBody().get("token")).isNotBlank();
    }

    @Test
    void loginReturnsRetryAfterAfterFiveFailedAttempts() {
        String username = "it" + unique();
        Map<String, Object> user = Map.of(
                "username", username, "email", username + "@example.com", "password", PASSWORD);
        assertThat(status(call(HttpMethod.POST, "/api/auth/register", null, null, user, OBJECT)))
                .isEqualTo(201);

        for (int attempt = 0; attempt < 5; attempt++) {
            ResponseEntity<Map<String, Object>> failed = call(HttpMethod.POST, "/api/auth/login",
                    null, null, Map.of("username", username, "password", "wrong-password"), OBJECT);
            assertThat(status(failed)).isEqualTo(401);
        }

        ResponseEntity<Map<String, Object>> blocked = call(HttpMethod.POST, "/api/auth/login",
                null, null, Map.of("username", username, "password", PASSWORD), OBJECT);
        assertThat(status(blocked)).isEqualTo(429);
        assertThat(blocked.getHeaders().getFirst("Retry-After")).isNotBlank();
    }

    @Test
    void protectedEndpointsNeedAToken() {
        assertThat(status(call(HttpMethod.GET, "/api/transactions", null, null, null, LIST))).isEqualTo(401);
        assertThat(status(call(HttpMethod.GET, "/api/alerts", null, null, null, LIST))).isEqualTo(401);
        assertThat(status(call(HttpMethod.GET, "/api/stats", null, null, null, OBJECT))).isEqualTo(401);
        assertThat(status(call(HttpMethod.GET, "/api/audit/recent", null, null, null, LIST))).isEqualTo(401);
    }

    @Test
    void openApiDocsArePublicButTransactionApiRemainsProtected() {
        ResponseEntity<Map<String, Object>> docs = call(
                HttpMethod.GET, "/v3/api-docs", null, null, null, OBJECT);

        assertThat(status(docs)).isEqualTo(200);
        assertThat(((Map<?, ?>) docs.getBody().get("paths"))
                .containsKey("/api/transactions")).isTrue();
        assertThat(status(call(HttpMethod.GET, "/api/transactions", null, null, null, LIST)))
                .isEqualTo(401);
    }

    @Test
    void badInputIsRejected() {
        Map<String, Object> shortPassword = Map.of("username", "it" + unique(),
                "email", "short@example.com", "password", "short");
        assertThat(status(call(HttpMethod.POST, "/api/auth/register", null, null, shortPassword, OBJECT))).isEqualTo(400);

        String token = registerAndLogin();
        long account = newAccount();

        assertThat(status(call(HttpMethod.POST, "/api/transactions", token, null,
                payment(account, "100.00", "IN", "dev-1"), OBJECT))).isEqualTo(400);          // no Idempotency-Key
        assertThat(status(pay(token, "it-" + unique(), payment(account, "0", "IN", "dev-1")))).isEqualTo(400);
        assertThat(status(pay(token, "it-" + unique(), payment(999_999_999L, "100.00", "IN", "dev-1")))).isEqualTo(404);
    }

    @Test
    void idempotentRetriesDoNotDuplicateTransactions() {
        String token = registerAndLogin();
        long account = newAccount();
        String key = "it-" + unique();
        Map<String, Object> body = payment(account, "1500.00", "IN", "dev-1");

        ResponseEntity<Map<String, Object>> first = pay(token, key, body);
        assertThat(status(first)).isEqualTo(201);
        assertThat(first.getBody()).containsEntry("decision", "APPROVE").containsEntry("reason", "No rules triggered");

        ResponseEntity<Map<String, Object>> retry = pay(token, key, body);
        assertThat(status(retry)).isEqualTo(200);
        assertThat(id(retry.getBody())).isEqualTo(id(first.getBody()));

        assertThat(status(pay(token, key, payment(account, "9999.00", "IN", "dev-1")))).isEqualTo(409);

        // Changed merchant, country, deviceId, or features with the same key must return 409
        assertThat(status(pay(token, key, Map.of("accountId", account, "merchant", "Other Shop",
                "amount", new BigDecimal("1500.00"), "currency", "INR", "country", "IN", "deviceId", "dev-1"))))
                .isEqualTo(409);
        assertThat(status(pay(token, key, payment(account, "1500.00", "US", "dev-1")))).isEqualTo(409);
        assertThat(status(pay(token, key, payment(account, "1500.00", "IN", "dev-2")))).isEqualTo(409);
        assertThat(status(pay(token, key, Map.of("accountId", account, "merchant", "IT Shop",
                "amount", new BigDecimal("1500.00"), "currency", "INR", "country", "IN", "deviceId", "dev-1",
                "features", Map.of("V1", 0.5)))))
                .isEqualTo(409);

        // Same request with different amount scale (1500.0 vs 1500.00) replays as 200
        ResponseEntity<Map<String, Object>> scaleRetry = pay(token, key, payment(account, "1500.0", "IN", "dev-1"));
        assertThat(status(scaleRetry)).isEqualTo(200);
        assertThat(id(scaleRetry.getBody())).isEqualTo(id(first.getBody()));

        ResponseEntity<List<Map<String, Object>>> stored = call(HttpMethod.GET,
                "/api/transactions?accountId=" + account, token, null, null, LIST);
        assertThat(stored.getBody()).hasSize(1);
    }

    @Test
    void flaggedPaymentBecomesAnAlertThatAnAnalystCanReview() {
        String token = registerAndLogin();
        long account = newAccount();

        ResponseEntity<Map<String, Object>> risky = pay(token, "it-" + unique(), payment(account, "75000.00", "IN", "dev-1"));
        assertThat(status(risky)).isEqualTo(201);
        assertThat(risky.getBody()).containsEntry("decision", "REVIEW");
        long transactionId = id(risky.getBody());

        Map<String, Object> alert = findAlert(token, "OPEN", transactionId).orElseThrow();
        assertThat(alert).containsEntry("status", "OPEN");
        String resolveUrl = "/api/alerts/" + id(alert) + "/resolve";

        ResponseEntity<Map<String, Object>> resolved = call(HttpMethod.PATCH, resolveUrl, token, null,
                Map.of("status", "CONFIRMED_FRAUD"), OBJECT);
        assertThat(status(resolved)).isEqualTo(200);
        assertThat(resolved.getBody()).containsEntry("status", "CONFIRMED_FRAUD");
        assertThat(resolved.getBody().get("reviewedBy")).isNotNull();

        assertThat(status(call(HttpMethod.PATCH, resolveUrl, token, null,
                Map.of("status", "FALSE_POSITIVE"), OBJECT))).isEqualTo(409);

        assertThat(findAlert(token, "OPEN", transactionId)).isEmpty();
        assertThat(findAlert(token, "CONFIRMED_FRAUD", transactionId)).isPresent();

        ResponseEntity<List<Map<String, Object>>> activity = call(HttpMethod.GET,
                "/api/audit/recent", token, null, null, LIST);
        assertThat(status(activity)).isEqualTo(200);
        assertThat(activity.getBody()).anySatisfy(entry -> {
            assertThat(entry.get("eventType")).isEqualTo("ALERT_REVIEWED");
            assertThat(entry.get("details").toString()).contains("alert=", "reviewer=");
        });
    }

    @Test
    void largeForeignPaymentIsBlocked() {
        String token = registerAndLogin();
        long account = newAccount();

        ResponseEntity<Map<String, Object>> response = pay(token, "it-" + unique(), payment(account, "80000.00", "US", "dev-1"));
        assertThat(status(response)).isEqualTo(201);
        assertThat(response.getBody()).containsEntry("decision", "BLOCK");
        assertThat((String) response.getBody().get("reason")).contains("HIGH_AMOUNT").contains("FOREIGN_COUNTRY");
    }

    @Test
    void sixthPaymentInAMinuteTriggersTheVelocityRule() {
        String token = registerAndLogin();
        long account = newAccount();

        List<String> decisions = new ArrayList<>();
        String lastReason = "";
        for (int i = 1; i <= 6; i++) {
            ResponseEntity<Map<String, Object>> response = pay(token, "it-" + unique(), payment(account, "10.00", "IN", "dev-1"));
            assertThat(status(response)).isEqualTo(201);
            decisions.add((String) response.getBody().get("decision"));
            lastReason = (String) response.getBody().get("reason");
        }

        assertThat(decisions).containsExactly("APPROVE", "APPROVE", "APPROVE", "APPROVE", "APPROVE", "REVIEW");
        assertThat(lastReason).contains("VELOCITY");
    }

    @Test
    void statsEndpointSummarisesTheData() {
        String token = registerAndLogin();
        pay(token, "it-" + unique(), payment(newAccount(), "20.00", "IN", "dev-1"));

        ResponseEntity<Map<String, Object>> stats = call(HttpMethod.GET, "/api/stats", token, null, null, OBJECT);
        assertThat(status(stats)).isEqualTo(200);
        assertThat(((Number) stats.getBody().get("totalTransactions")).longValue()).isGreaterThanOrEqualTo(1);
        assertThat((List<?>) stats.getBody().get("daily")).hasSize(7);
        Map<String, Number> openAlertsByDecision =
                (Map<String, Number>) stats.getBody().get("openAlertsByDecision");
        long alertDecisionTotal = openAlertsByDecision.values().stream().mapToLong(Number::longValue).sum();
        assertThat(alertDecisionTotal).isEqualTo(((Number) stats.getBody().get("openAlerts")).longValue());
    }

    @Test
    void filteredStatsUseUtcWindowAndIncludeZeroActivityDates() {
        String token = registerAndLogin();

        Instant from = Instant.parse("2000-01-01T00:00:00Z");
        Instant to = Instant.parse("2000-01-04T00:00:00Z");
        String path = "/api/stats?from=" + from + "&to=" + to;
        ResponseEntity<Map<String, Object>> response = call(HttpMethod.GET, path, token, null, null, OBJECT);

        assertThat(status(response)).isEqualTo(200);
        assertThat(((List<?>) response.getBody().get("daily"))).hasSize(3);
        assertThat(((Number) response.getBody().get("totalTransactions")).longValue()).isZero();
        assertThat((List<Map<String, Object>>) response.getBody().get("daily"))
                .allSatisfy(day -> {
                    assertThat(((Number) day.get("approve")).longValue()).isZero();
                    assertThat(((Number) day.get("review")).longValue()).isZero();
                    assertThat(((Number) day.get("block")).longValue()).isZero();
                });
    }

    @Test
    void transactionSearchMatchesSupportedFieldsAndDecisionFilter() {
        String token = registerAndLogin();
        long accountId = newAccount();
        ResponseEntity<Map<String, Object>> created = pay(token, "it-" + unique(),
                payment(accountId, "20.00", "IN", "dev-search"));
        long transactionId = id(created.getBody());

        for (String search : List.of(Long.toString(transactionId), Long.toString(accountId),
                "IT Shop", "IN", "dev-search")) {
            ResponseEntity<List<Map<String, Object>>> result = call(HttpMethod.GET,
                    "/api/transactions?search=" + search + "&decision=APPROVE", token, null, null, LIST);
            assertThat(status(result)).isEqualTo(200);
            assertThat(result.getBody()).anySatisfy(row ->
                    assertThat(((Number) row.get("id")).longValue()).isEqualTo(transactionId));
        }

        Instant createdAt = Instant.parse(created.getBody().get("createdAt").toString());
        String window = "/api/transactions?from=" + createdAt.minusSeconds(1) + "&to=" + createdAt.plusSeconds(1);
        ResponseEntity<List<Map<String, Object>>> filtered = call(HttpMethod.GET, window,
                token, null, null, LIST);
        assertThat(status(filtered)).isEqualTo(200);
        assertThat(filtered.getBody()).anySatisfy(row ->
                assertThat(((Number) row.get("id")).longValue()).isEqualTo(transactionId));

        // Exclusive upper bound at createdAt excludes the transaction
        String excluded = "/api/transactions?from=" + createdAt.minusSeconds(10) + "&to=" + createdAt;
        ResponseEntity<List<Map<String, Object>>> excludedRes = call(HttpMethod.GET, excluded,
                token, null, null, LIST);
        assertThat(status(excludedRes)).isEqualTo(200);
        assertThat(excludedRes.getBody()).noneSatisfy(row ->
                assertThat(((Number) row.get("id")).longValue()).isEqualTo(transactionId));

        // Non-matching search returns empty list
        ResponseEntity<List<Map<String, Object>>> empty = call(HttpMethod.GET,
                "/api/transactions?search=no-such-merchant-" + unique(), token, null, null, LIST);
        assertThat(status(empty)).isEqualTo(200);
        assertThat(empty.getBody()).isEmpty();
    }

    @Test
    void statsWindowsAndInvalidRangesReturnExpectedStatusesAndErrorShape() {
        String token = registerAndLogin();
        ResponseEntity<Map<String, Object>> created = pay(token, "it-" + unique(),
                payment(newAccount(), "25.00", "IN", "dev-win"));
        Instant createdAt = Instant.parse(created.getBody().get("createdAt").toString());

        // 24h / 7d / 30d style UTC windows
        for (int days : List.of(1, 7, 30)) {
            Instant from = createdAt.minusSeconds(days * 86400L);
            Instant to = createdAt.plusSeconds(60);
            ResponseEntity<Map<String, Object>> res = call(HttpMethod.GET,
                    "/api/stats?from=" + from + "&to=" + to, token, null, null, OBJECT);
            assertThat(status(res)).isEqualTo(200);
            assertThat(((Number) res.getBody().get("totalTransactions")).longValue()).isGreaterThanOrEqualTo(1);
        }

        // Exact window containing the newly created transaction
        ResponseEntity<Map<String, Object>> exact = call(HttpMethod.GET,
                "/api/stats?from=" + createdAt + "&to=" + createdAt.plusSeconds(1), token, null, null, OBJECT);
        assertThat(status(exact)).isEqualTo(200);
        assertThat(((Number) exact.getBody().get("totalTransactions")).longValue()).isGreaterThanOrEqualTo(1);

        // Missing bound, reversed range, and >366 days return 400 with canonical JSON error shape
        List<String> badPaths = List.of(
                "/api/stats?from=2026-12-01T00:00:00Z",
                "/api/stats?from=2026-12-05T00:00:00Z&to=2026-12-01T00:00:00Z",
                "/api/stats?from=2025-01-01T00:00:00Z&to=2026-01-03T00:00:00Z",
                "/api/transactions?from=2026-12-05T00:00:00Z&to=2026-12-01T00:00:00Z"
        );
        for (String bad : badPaths) {
            ResponseEntity<Map<String, Object>> err = call(HttpMethod.GET, bad, token, null, null, OBJECT);
            assertThat(status(err)).isEqualTo(400);
            assertThat(err.getBody()).containsKeys("timestamp", "status", "error", "message", "path");
            assertThat(((Number) err.getBody().get("status")).intValue()).isEqualTo(400);
        }
    }

    @Test
    void requestIdHeaderIsGeneratedAndPropagated() {
        String token = registerAndLogin();

        ResponseEntity<Map<String, Object>> generated = call(HttpMethod.GET, "/api/stats", token, null, null, OBJECT);
        assertThat(status(generated)).isEqualTo(200);
        assertThat(generated.getHeaders().getFirst("X-Request-Id")).isNotBlank();

        String customId = "req-" + unique();
        ResponseEntity<Map<String, Object>> echoed = http.get()
                .uri("/api/stats")
                .header("Authorization", "Bearer " + token)
                .header("X-Request-Id", customId)
                .retrieve()
                .toEntity(OBJECT);
        assertThat(status(echoed)).isEqualTo(200);
        assertThat(echoed.getHeaders().getFirst("X-Request-Id")).isEqualTo(customId);
    }

    @Test
    void auditRecentReturnsOkForAuthenticatedAnalyst() {
        String token = registerAndLogin();
        ResponseEntity<List<Map<String, Object>>> res = call(HttpMethod.GET,
                "/api/audit/recent", token, null, null, LIST);
        assertThat(status(res)).isEqualTo(200);
        assertThat(res.getBody()).isNotNull();
    }

    @Test
    void actuatorHealthIsPublicAndPrometheusRequiresAuthAndExposesCustomCounters() {
        ResponseEntity<Map<String, Object>> health = call(HttpMethod.GET,
                "/actuator/health", null, null, null, OBJECT);
        assertThat(status(health)).isEqualTo(200);
        assertThat(health.getBody()).containsEntry("status", "UP");
        assertThat(health.getBody()).doesNotContainKey("components");

        ResponseEntity<String> unauthProm = http.get()
                .uri("/actuator/prometheus")
                .retrieve()
                .toEntity(String.class);
        assertThat(status(unauthProm)).isEqualTo(401);

        String token = registerAndLogin();
        // Trigger a payment with features against unreachable ml.base-url to increment both counters
        Map<String, Object> withFeatures = new java.util.HashMap<>(payment(newAccount(), "150.00", "IN", "dev-obs"));
        withFeatures.put("features", Map.of("Amount", 150.0));
        ResponseEntity<Map<String, Object>> created = pay(token, "obs-" + unique(), withFeatures);
        assertThat(status(created)).isEqualTo(201);

        ResponseEntity<String> analystProm = http.get()
                .uri("/actuator/prometheus")
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .toEntity(String.class);
        assertThat(status(analystProm)).isEqualTo(403);

        String adminToken = jwt.generate(new User("it-admin-" + unique(), "admin@example.com", "unused", Role.ADMIN));
        ResponseEntity<String> prom = http.get()
                .uri("/actuator/prometheus")
                .header("Authorization", "Bearer " + adminToken)
                .retrieve()
                .toEntity(String.class);
        assertThat(status(prom)).isEqualTo(200);
        assertThat(prom.getBody())
                .contains("payments_decisions_total")
                .contains("ml_fallback_total");
    }

    @Test
    void refreshCookieRotatesRequiresCsrfAndRevokesOnLogout() {
        String username = "it" + unique();
        Map<String, Object> user = Map.of(
                "username", username, "email", username + "@example.com", "password", PASSWORD);
        assertThat(status(call(HttpMethod.POST, "/api/auth/register", null, null, user, OBJECT))).isEqualTo(201);

        ResponseEntity<Map<String, Object>> login = call(HttpMethod.POST, "/api/auth/login", null, null,
                Map.of("username", username, "password", PASSWORD), OBJECT);
        assertThat(status(login)).isEqualTo(200);
        String setCookie = login.getHeaders().getFirst("Set-Cookie");
        assertThat(setCookie).contains("fraudguard_refresh=").contains("HttpOnly").contains("SameSite=Lax");
        String cookiePair = setCookie.split(";")[0];

        // Refresh without CSRF header must be rejected with 403
        ResponseEntity<Map<String, Object>> missingCsrf = http.post()
                .uri("/api/auth/refresh")
                .header("Cookie", cookiePair)
                .retrieve()
                .toEntity(OBJECT);
        assertThat(status(missingCsrf)).isEqualTo(403);

        // Refresh with CSRF header rotates token and returns a new access JWT
        ResponseEntity<Map<String, Object>> refreshed = http.post()
                .uri("/api/auth/refresh")
                .header("Cookie", cookiePair)
                .header("X-FraudGuard-CSRF", "1")
                .retrieve()
                .toEntity(OBJECT);
        assertThat(status(refreshed)).isEqualTo(200);
        assertThat((String) refreshed.getBody().get("token")).isNotBlank();
        String newCookiePair = refreshed.getHeaders().getFirst("Set-Cookie").split(";")[0];
        assertThat(newCookiePair).isNotEqualTo(cookiePair);

        // Old refresh cookie reuse is rejected with 401
        ResponseEntity<Map<String, Object>> reuse = http.post()
                .uri("/api/auth/refresh")
                .header("Cookie", cookiePair)
                .header("X-FraudGuard-CSRF", "1")
                .retrieve()
                .toEntity(OBJECT);
        assertThat(status(reuse)).isEqualTo(401);

        // Logout revokes the active refresh cookie and clears it
        ResponseEntity<Void> logout = http.post()
                .uri("/api/auth/logout")
                .header("Cookie", newCookiePair)
                .header("X-FraudGuard-CSRF", "1")
                .retrieve()
                .toBodilessEntity();
        assertThat(status(logout)).isEqualTo(204);
        assertThat(logout.getHeaders().getFirst("Set-Cookie")).contains("Max-Age=0");

        // Refresh after logout is rejected with 401
        ResponseEntity<Map<String, Object>> afterLogout = http.post()
                .uri("/api/auth/refresh")
                .header("Cookie", newCookiePair)
                .header("X-FraudGuard-CSRF", "1")
                .retrieve()
                .toEntity(OBJECT);
        assertThat(status(afterLogout)).isEqualTo(401);
    }

    @Test
    void fraudRulesRequireAdminRoleAndRecordAuditHistory() {
        String analystToken = registerAndLogin();
        assertThat(status(call(HttpMethod.GET, "/api/rules", analystToken, null, null, LIST))).isEqualTo(403);
        assertThat(status(call(HttpMethod.GET, "/api/rules/audit", analystToken, null, null, LIST))).isEqualTo(403);
        assertThat(status(call(HttpMethod.PATCH, "/api/rules/HIGH_AMOUNT", analystToken, null,
                Map.of("enabled", true, "weight", 0.5, "thresholdValue", 60000), OBJECT))).isEqualTo(403);

        String adminToken = jwt.generate(new User("it-rule-admin-" + unique(), "admin@example.com", "unused", Role.ADMIN));
        ResponseEntity<List<Map<String, Object>>> rules = call(HttpMethod.GET, "/api/rules", adminToken, null, null, LIST);
        assertThat(status(rules)).isEqualTo(200);
        assertThat(rules.getBody()).hasSize(4);

        ResponseEntity<Map<String, Object>> updated = call(HttpMethod.PATCH, "/api/rules/HIGH_AMOUNT", adminToken, null,
                Map.of("enabled", true, "weight", 0.55, "thresholdValue", 60000), OBJECT);
        assertThat(status(updated)).isEqualTo(200);
        assertThat(((Number) updated.getBody().get("thresholdValue")).doubleValue()).isEqualTo(60000.0);

        ResponseEntity<List<Map<String, Object>>> audit = call(HttpMethod.GET, "/api/rules/audit", adminToken, null, null, LIST);
        assertThat(status(audit)).isEqualTo(200);
        assertThat(audit.getBody()).anySatisfy(entry ->
                assertThat(entry.get("ruleCode")).isEqualTo("HIGH_AMOUNT"));

        // Restore seeded default so other tests keep deterministic rule behavior
        assertThat(status(call(HttpMethod.PATCH, "/api/rules/HIGH_AMOUNT", adminToken, null,
                Map.of("enabled", true, "weight", 0.50, "thresholdValue", 50000), OBJECT))).isEqualTo(200);
    }
}
