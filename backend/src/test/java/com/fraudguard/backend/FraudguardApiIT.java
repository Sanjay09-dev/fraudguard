package com.fraudguard.backend;

import com.fraudguard.backend.account.Account;
import com.fraudguard.backend.account.AccountRepository;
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
    }
}
