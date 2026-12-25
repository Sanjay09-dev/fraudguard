# FraudGuard — Technical Interview Notes (10 Honest Q&As)

All numbers below come directly from `ml-service/models/metrics.json`, `docs/performance.md`, and verified CI/local test runs.

---

### 1. Why split the system into a Spring Boot backend and a separate Python FastAPI ML service?
Payment scoring, transactional integrity, JWT auth, idempotency, and audit persistence belong in a strongly typed service (`Spring Boot 4.2` / `Java 25`), while XGBoost training and inference naturally live in Python (`FastAPI` + `scikit-learn` + `xgboost`). Separating them lets the ML service fail, restart, or scale independently without taking down payment ingestion. The tradeoff is an internal HTTP hop (measured locally at +8.18 ms p50 and +11.37 ms p95 in `docs/performance.md`), plus operational overhead of running two runtimes.

### 2. Why does the ML HTTP call happen *outside* the database transaction?
If the backend called `ml-service` inside `@Transactional`, a slow or hanging ML request would hold a PostgreSQL connection open for up to the timeout duration (200 ms connect + 500 ms read), quickly exhausting the connection pool under load. Instead, `TransactionService` evaluates rules and invokes the ML client before starting the single DB transaction that atomically saves the `transactions` row, optional `alerts` row, and `audit_log` row.

### 3. How does idempotency work, and what happens if a key is reused with a different payload?
Every `POST /api/transactions` requires an `Idempotency-Key` header enforced by a database `UNIQUE` constraint. Flyway `V3__transaction_request_hash.sql` adds a canonical SHA-256 `request_hash` computed over account ID, merchant, normalized amount, currency, country, `deviceId`, and sorted `features`.
- Same key + same hash → returns HTTP `200` with the original persisted decision.
- Same key + different hash → returns HTTP `409 Conflict`.
- Legacy rows created before `V3` (null `request_hash`) fall back to comparing account and amount.

### 4. How do the ML fallback and circuit breaker work?
The Java ML client uses a `200 ms` connect timeout and a `500 ms` read timeout. After **3 consecutive failures** (timeouts, connection errors, or 5xx responses), the circuit breaker opens for **30 seconds**, skipping network calls so requests don't pile up waiting on a dead service. Client errors (HTTP 4xx) do not open the circuit. While open or degraded, the backend logs `ML circuit open ... using rules only`, scores with the four Java rules alone, and records `ML unavailable, rules only` in the decision reason.

### 5. Why `final_score = max(rule_score, ml_score)` instead of a weighted average or meta-model?
`max()` is simple, explainable, and conservative: a strong deterministic signal (e.g., velocity + foreign country) cannot be diluted by a low ML score, and an ML anomaly on a small payment isn't suppressed by clean rule signals. The ML service rescales its raw probability so its validation-selected F1 threshold maps to `0.5` (falling inside `REVIEW`: `0.40–0.79`). The honest weakness is that `max()` isn't calibrated and doesn't learn interactions between rules and model features—a production system would train a calibrated blending model on analyst outcomes.

### 6. Why did you switch from a random split to a chronological split and 5-fold `TimeSeriesSplit`?
Fraud patterns shift over time. A random split leaks future transactions into training and inflates metrics. In `ml-service/train.py`, rows are sorted by `Time` and split once: first 70% fit (`199,364` rows, `384` fraud), next 15% validation (`42,721` rows, `56` fraud) for early stopping and F1 threshold selection, and final 15% test (`42,722` rows, `52` fraud) touched once. Five-fold expanding-window `TimeSeriesSplit` CV over fit+validation gives XGBoost PR-AUC `0.7943 ± 0.0545` vs Logistic Regression `0.7658 ± 0.0734`. On the final chronological test set, XGBoost achieves PR-AUC `0.7551` (ROC-AUC `0.9429`, precision `0.7959`, recall `0.7500`, 39 caught / 13 missed / 10 false alarms) vs Logistic Regression PR-AUC `0.7082` (ROC-AUC `0.9765`, precision `0.9429`, recall `0.6346`, 33 caught / 19 missed / 2 false alarms).

### 7. Why is accuracy omitted, and why is 52 fraud cases in the test set a caveat?
The dataset has 492 fraud rows out of 284,807 (`0.17%`). Predicting "not fraud" for everything gets ~99.8% accuracy while catching zero fraud, so accuracy is misleading. PR-AUC focuses on the minority fraud class (precision vs recall). However, with only **52 fraud cases** in the final chronological test window, every metric is noisy—catching or missing just 2–3 transactions swings recall by ~4–6 percentage points. That is why the repo explicitly reports the confusion counts and CV standard deviations rather than claiming a fixed real-world accuracy.

### 8. What are the weaknesses of your current login throttling?
`POST /api/auth/login` allows 5 failed attempts per lower-cased username within 15 minutes before returning HTTP `429` with `Retry-After`. Because counters live in JVM memory per instance:
- They reset on restart and are not shared across multiple backend replicas (would need Redis or a DB store in prod).
- There is no IP-based rate limiting, so an attacker who knows a valid username can intentionally lock that user out for 15 minutes.

### 9. What about the single-currency rule and the PCA dataset mismatch?
Two honest scope limits:
- `HIGH_AMOUNT` compares the raw numeric amount against `50,000` regardless of `currency` (e.g., `INR` vs `EUR`). A real system would normalize to a base currency using FX rates.
- The ULB public dataset's features `V1–V28` are anonymised PCA components with no country or device columns. So in FraudGuard, Java rules evaluate behavioral context (velocity, foreign country, new device, amount), while XGBoost scores the optional PCA `features` vector. Real deployment would train directly on institution-specific raw/engineered features.

### 10. Why is the JWT stored in `sessionStorage`, and what are the caveats on the k6 load test?
- **`sessionStorage` JWT:** Simple for a stateless SPA with no server-side session store, and automatically cleared when the browser tab closes. The tradeoff is that any XSS script on the page can read the token. A production app would use `httpOnly`, `Secure`, `SameSite` cookies (plus CSRF protection and short-lived access tokens with refresh rotation).
- **Load test caveats (`docs/performance.md`):** Both k6 runs (rules-only: 749 reqs, p50 `16.58 ms`, p95 `35.28 ms`, p99 `40.56 ms`; ML-enabled: 750 reqs, p50 `24.76 ms`, p95 `46.65 ms`, p99 `52.94 ms`; `0.00%` errors) ran on a single local Docker Compose host peaking at `14.99 iters/s`, with no TLS/Caddy hop and unrecorded host CPU/RAM specs. They verify local regression guardrails—not production throughput or SLOs.
