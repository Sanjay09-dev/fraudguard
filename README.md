[![CI](https://github.com/Sanjay09-dev/fraudguard/actions/workflows/ci.yml/badge.svg)](https://github.com/Sanjay09-dev/fraudguard/actions/workflows/ci.yml)

# Fraudguard

Real-time transaction fraud detection. Every payment is scored by a rule engine and a machine-learning model. Risky payments are held for a human analyst, who confirms fraud or marks a false positive in a web dashboard. The whole stack starts with one `docker compose up`.

![Alert queue](docs/screenshots/alerts.png)

| | |
|---|---|
| ![Login](docs/screenshots/login.png) | ![Overview](docs/screenshots/overview.png) |
| ![Transactions](docs/screenshots/transactions.png) | |

<!-- Demo video: add the link here -->

## What it does

- Accepts payments through a REST API and returns a decision within milliseconds: **approve**, **review**, or **block**.
- Scores each payment with four behavioural rules (Java) and an XGBoost model (Python), and keeps the higher of the two scores.
- Keeps working when the model is slow or down: it falls back to rules only and says so in the decision reason.
- Creates an alert for every flagged payment. Analysts review alerts in the dashboard, and every decision is written to an audit log.
- Handles retried requests safely with idempotency keys, so a payment is never recorded twice.

## Architecture

```mermaid
flowchart LR
    Analyst["Analyst browser"] --> FE["Frontend<br/>React + nginx"]
    FE -->|"/api"| BE["Backend<br/>Spring Boot"]
    Source["Payment source<br/>or simulator"] --> BE
    BE --> DB[("PostgreSQL")]
    BE -->|"REST, 500 ms timeout,<br/>circuit breaker"| ML["ML service<br/>FastAPI + XGBoost"]
```

### How one payment is decided

```mermaid
sequenceDiagram
    participant C as Client
    participant B as Backend
    participant R as Rule engine
    participant M as ML service
    participant D as PostgreSQL
    C->>B: POST /api/transactions (JWT, Idempotency-Key)
    B->>D: Has this key been used before?
    alt same key, same request
        B-->>C: 200 with the original result
    else new request
        B->>R: Score with the four rules
        B->>M: Score optional feature vector (when supplied)
        Note over B,M: Slow or unavailable? Use rules only
        B->>B: final score = max(rule score, ML score)
        B->>D: Save payment, alert (if flagged) and audit row in one transaction
        B-->>C: 201 with decision and reasons
    end
```

### Scoring

| Rule | Fires when | Weight |
|---|---|---|
| `HIGH_AMOUNT` | amount is 50,000 or more | 0.50 |
| `VELOCITY` | 6th or later payment from the account within 60 seconds (5 prior payments already exist) | 0.60 |
| `FOREIGN_COUNTRY` | payment country differs from the account's home country | 0.35 |
| `NEW_DEVICE` | the account has history but this device has not been seen before | 0.25 |

Rule weights are added and capped at 1.0. The ML service returns a score rescaled so that the model's own decision threshold equals 0.5. The final score is the higher of the two.

| Final score | Decision |
|---|---|
| below 0.40 | Approve |
| 0.40 to below 0.80 | Review (alert created) |
| 0.80 or more | Block (alert created) |

A single weak signal on its own (for example a foreign country) is approved. Combinations are flagged. All thresholds are configurable in `application.properties`.

## Tech stack

| Layer | Technology |
|---|---|
| Backend | Java 25, Spring Boot 4.2, Spring Security (JWT), Spring Data JPA |
| Database | PostgreSQL 17, Flyway migrations |
| ML service | Python 3.12, FastAPI, XGBoost, scikit-learn |
| Frontend | React, Vite, Tailwind CSS, Recharts |
| Delivery | Docker Compose, nginx, GitHub Actions |
| Tests | JUnit 5, Mockito, AssertJ, pytest |

## Run it

### With Docker (recommended)

You need Docker with Compose v2.

```powershell
git clone https://github.com/Sanjay09-dev/fraudguard.git
cd fraudguard
Copy-Item .env.example .env
```

Edit `.env` and set `DB_PASSWORD` (letters and numbers) and `JWT_SECRET` (a random string of at least 32 characters, for example from `openssl rand -base64 48`). Then:

```powershell
docker compose up --build -d
docker compose ps           # wait until postgres, ml-service and backend are healthy
```

The first build takes several minutes.

#### Startup and login troubleshooting

| What you see | Meaning | Fix |
|---|---|---|
| `401` when logging in | The username is not registered, or the password does not match | Register a new user with the command below. |
| `429` when logging in | Five failed attempts for that username (or 20 from the same IP) triggered the 15-minute throttle | Wait for the window to expire, or flush the `login:rl:*` keys in Redis (or restart `backend` if Redis is unavailable). |
| Connection refused | The stack is not running, or the backend is not ready | Run `docker compose up -d`, then wait until `docker compose ps` shows the backend as healthy. |
| `409 "Username already taken"` when registering | That username is already registered; registration does not replace its password | Sign in with the existing account, or register with a different username and email. |

If you do not already have a user, register one:

```powershell
$registration = @{
  username = "demo"
  email = "demo@example.com"
  password = "YOUR_PASSWORD"
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/auth/register" `
  -ContentType "application/json" -Body $registration
```

Open http://localhost:3000 and sign in. Stop everything with `docker compose down` (add `-v` to also delete the database).

Only ports 3000 (dashboard) and 8080 (API) are published. The database and the ML service are reachable only inside the Docker network.

### Generate demo traffic

The simulator replays real rows from the public credit card fraud dataset through the API. Download `creditcard.csv` from [Kaggle (Credit Card Fraud Detection, ULB Machine Learning Group)](https://www.kaggle.com/datasets/mlg-ulb/creditcardfraud) into `ml-service/data/`. The file is not stored in this repository. Then:

```powershell
Set-Location ml-service
New-Item -ItemType Directory -Force data | Out-Null
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
python simulate.py --user demo --password YOUR_PASSWORD
```

It sends 200 normal and 20 fraud rows. New alerts appear in the dashboard within seconds.
On macOS or Linux, activate the environment with `source .venv/bin/activate`.

### See the fallback work

From the repository root, run:

```powershell
docker compose stop ml-service
.\ml-service\.venv\Scripts\python.exe .\ml-service\simulate.py --user demo --password YOUR_PASSWORD --normal 5 --fraud 5 --delay 0.2
docker compose logs backend | Select-String -Pattern "circuit"
docker compose start ml-service
```

Every request still succeeds. The backend logs `ML circuit open ... using rules only`, and the affected transactions say `ML unavailable, rules only` in their reason. Without the model, the fraud rows are approved because the rules cannot see them. That gap is what the model fills.

### For development (without Docker)

Start each service in a separate PowerShell terminal. The backend needs a local PostgreSQL database named `fraudguard`.

```powershell
# Backend
Set-Location backend
$env:DB_PASSWORD = "your-local-db-password"
$env:JWT_SECRET = "your-local-secret-at-least-32-characters"
.\mvnw.cmd spring-boot:run
```

```powershell
# ML service
Set-Location ml-service
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
uvicorn app:app --port 8000
```

```powershell
# Frontend (proxies /api to the backend on port 8080)
Set-Location frontend
npm ci
npm run dev
# http://localhost:5173
```

## API

Interactive API documentation is available at [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html) after starting the stack. Use **Authorize** to enter a JWT for protected endpoints.

All API endpoints except `/api/auth/**` need `Authorization: Bearer <token>`. Access tokens last 15 minutes; the dashboard also receives a 7-day `httpOnly`, `SameSite=Lax` refresh cookie (`Path=/api/auth`, `COOKIE_SECURE=true` in HTTPS production) and keeps the access JWT in memory only.

| Method and path | Purpose | Notes |
|---|---|---|
| `POST /api/auth/register` | Create a user (role `ANALYST`) | 201, 400 for invalid input, or 409 if the username or email exists |
| `POST /api/auth/login` | Get a short-lived JWT + `httpOnly` refresh cookie | 200, 400 for invalid input, 401 on wrong credentials, or 429 after five failures (`Retry-After` header) |
| `POST /api/auth/refresh` | Rotate refresh cookie and renew access JWT | Requires `X-FraudGuard-CSRF: 1` header; 200 renewed, 401 missing/expired/revoked cookie, 403 missing CSRF header |
| `POST /api/auth/logout` | Revoke refresh token in PostgreSQL and clear cookie | Requires `X-FraudGuard-CSRF: 1` header; 204 success, 403 missing CSRF header |
| `GET /api/me` | Current user and authorities | |
| `POST /api/accounts` | Create an account with a home country | 201, 400 for invalid input, or 409 for a duplicate account number. Any authenticated user; admin role is not required |
| `GET /api/accounts` | List accounts | `page` (default 0), `size` (default 20, max 100) |
| `POST /api/transactions` | Submit a payment and get a decision | Header `Idempotency-Key` required. 201 new, 200 replay, 409 key reused with a different request (SHA-256 fingerprint over account, merchant, normalized amount, currency, country, deviceId, and sorted features; legacy rows without a stored hash fall back to account + amount), 404 unknown account, 400 invalid |
| `GET /api/transactions` | List payments, newest first | `accountId`, `decision`, `search` (transaction/account ID, merchant, country, or device), `from` (inclusive UTC instant), `to` (exclusive UTC instant), `page` (default 0), `size` (default 20, max 100). A date window requires both bounds and cannot exceed 366 days |
| `GET /api/alerts` | List alerts with their transaction | Analyst or admin role. `status` (`OPEN`, `CONFIRMED_FRAUD`, `FALSE_POSITIVE`), `page` (default 0), `size` (default 20, max 100) |
| `PATCH /api/alerts/{id}/resolve` | Record an analyst decision | Analyst or admin role. Body `{"status":"CONFIRMED_FRAUD"}` or `FALSE_POSITIVE`. 200 success, 400 invalid status, 404 unknown alert, 409 already reviewed |
| `GET /api/stats` | Transaction decisions and alert outcomes | Without a date window, retains the all-time decision totals and last 7 UTC days. Optional `from` (inclusive UTC instant) and `to` (exclusive UTC instant) filter transaction totals and daily activity and include zero-activity UTC dates. Open-alert counts and `openAlertsByDecision` are current queue counts, independent of the selected window |
| `GET /api/audit/recent` | Recent analyst alert reviews | Analyst or admin role; returns up to five persisted `ALERT_REVIEWED` audit events |
| `GET /api/rules` | List configurable fraud rules | Admin role only (`403` for `ANALYST`). Returns enabled state, weight, threshold, and metadata from PostgreSQL (`Flyway V5`) |
| `PATCH /api/rules/{code}` | Update a fraud rule | Admin role only. Updates `enabled`, `weight` (0–1), and threshold (`HIGH_AMOUNT`/`VELOCITY`) and writes a `fraud_rule_audit` record |
| `GET /api/rules/audit` | Recent rule configuration changes | Admin role only; returns up to 20 most recent `fraud_rule_audit` entries |
| `GET /actuator/health` | Public backend health probe | Returns `{"status":"UP"}` without internal details (`show-details=never`) |
| `GET /actuator/prometheus` | Prometheus metrics scrape | Requires JWT (`Authorization: Bearer <token>`); exposes `payments_decisions_total{decision=...}` and `ml_fallback_total` |

`decisions.REVIEW` counts transactions whose stored decision is `REVIEW`; `alertStatuses.OPEN` counts alert records awaiting action. Because both `REVIEW` and `BLOCK` transactions create alerts, these values are different measures. Use `openAlertsByDecision` to see which transaction decisions account for the open queue.

Example payment:

```powershell
$token = "PASTE_JWT_FROM_LOGIN_HERE"
$payment = @{
  accountId = 1
  merchant = "Test"
  amount = 80000.00
  currency = "INR"
  country = "US"
  deviceId = "dev-1"
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/transactions" `
  -Headers @{ Authorization = "Bearer $token"; "Idempotency-Key" = "order-1001" } `
  -ContentType "application/json" -Body $payment
```

```json
{
  "id": 12,
  "accountId": 1,
  "merchant": "Test",
  "amount": 80000.00,
  "currency": "INR",
  "country": "US",
  "deviceId": "dev-1",
  "decision": "BLOCK",
  "reason": "FOREIGN_COUNTRY (country US differs from home country IN); HIGH_AMOUNT (amount 80000 >= limit 50000)",
  "score": 0.8500,
  "mlScore": null,
  "createdAt": "2026-11-23T10:07:22.761295Z"
}
```

A payment may also carry an optional `features` object (`V1` to `V28` and `Amount`). When present, the backend asks the ML service to score it. See the note on the dataset below for why. The internal ML service exposes `GET /health` (liveness), `GET /ready` (200 only when the model and feature list are loaded, 503 otherwise), `GET /model/info` (version, feature list, threshold, and aggregate metrics from `models/metrics.json`), and `POST /predict` (rejects missing, unknown, or non-finite features with HTTP 422).

## Machine-learning evaluation

**Data.** The public [Credit Card Fraud Detection](https://www.kaggle.com/datasets/mlg-ulb/creditcardfraud) dataset: 284,807 card transactions by European cardholders, of which 492 (0.17%) are fraud. Its features `V1` to `V28` are anonymised PCA components, plus `Amount`. `Time` is used only to order rows for evaluation; it is not a model feature.

**Method.**

- Rows are sorted by `Time` and split once: first 70% for fitting, next 15% for validation, last 15% for test. The final test window is used once for the numbers below.
- Validation is used for XGBoost early stopping and to choose each model's F1-maximising probability threshold; the test window does not influence either.
- Five expanding-window `TimeSeriesSplit` folds run over the fit and validation portion. Each fold chooses its own threshold using that fold's validation window. The table reports the mean and sample standard deviation across folds.
- Class imbalance is handled with class weights (logistic regression) and a moderate positive-class weight (XGBoost, square root of the imbalance ratio).
- Accuracy is not reported, because predicting "legitimate" for everything scores 99.8% on this data.

**Results on the final chronological test set** (42,722 transactions, 52 of them fraud):

| Model | PR-AUC | ROC-AUC | Precision | Recall | Caught | Missed | False alarms |
|---|---|---|---|---|---|---|---|
| Logistic regression (baseline) | 0.7082 | 0.9765 | 0.9429 | 0.6346 | 33 | 19 | 2 |
| **XGBoost** | **0.7551** | 0.9429 | 0.7959 | 0.7500 | 39 | 13 | 10 |

**Five-fold time-series cross-validation** (mean ± sample standard deviation at each fold's own validation-selected threshold):

| Model | PR-AUC | Precision | Recall |
|---|---:|---:|---:|
| Logistic regression | 0.7658 ± 0.0734 | 0.8510 ± 0.0622 | 0.7202 ± 0.0551 |
| XGBoost | 0.7943 ± 0.0545 | 0.9032 ± 0.0697 | 0.7841 ± 0.0534 |

These chronological test results are lower in PR-AUC and recall for both models than the previous random-split evaluation. The new protocol better reflects evaluating on later transactions. The saved metrics are in `ml-service/models/metrics.json`, and `ml-service/train.py` reproduces them.

**Limits you should know about.**

- Only 52 fraud cases are in the test set, so every number above is noisy. A change of a few cases moves recall by several points.
- This is one chronological split of one public dataset; it does not establish performance across other time periods or institutions.
- One public dataset, and its features are anonymised. The model cannot see country or device, so the Java rules cover behaviour while the model scores the supplied feature vector. The simulator replays dataset rows to feed it.
- Some simulator rows were part of the training data. The simulator is a demo and not an evaluation, so quote the table above and not the simulator output.
- Probabilities are not calibrated. The score rescaling only anchors the model's threshold at 0.5.

## Performance

Measured locally with `k6` ([loadtest/payments.js](loadtest/payments.js)) on 2026-12-25 against the Docker Compose stack (4 ramping stages `2 → 5 → 10 → 15 req/s`, `2m0s`, `vus_max=10`). Full details, host setup, and caveats are in [docs/performance.md](docs/performance.md).

| Mode | Error rate | `payment_latency_ms` p50 | p95 | p99 |
|---|---:|---:|---:|---:|
| Rules-only (`WITH_FEATURES=false`, n=749) | 0.00% | 16.58 ms | 35.28 ms | 40.56 ms |
| ML-enabled (`WITH_FEATURES=true`, n=750) | 0.00% | 24.76 ms | 46.65 ms | 52.94 ms |

Both runs passed all configured regression guardrails (error rate `< 1%`, p95 `< 100 ms`, p99 `< 200 ms`). These are single-host local numbers at `14.99 iters/s` peak, not production SLOs.

## Design decisions

| Concern | How it is handled |
|---|---|
| Retried or duplicate requests | `Idempotency-Key` stored under a UNIQUE constraint with a canonical SHA-256 `request_hash` over account, merchant, normalized amount, currency, country, `deviceId`, and sorted `features` (Flyway `V3`). Concurrent duplicates return the winning result. Reusing a key with a different request returns 409; legacy rows without a stored hash fall back to account + amount. |
| ML service slow or down | 200 ms connect and 500 ms read timeouts. After 3 consecutive failures the client skips the call for 30 seconds. Decisions continue with rules only and the reason says so. Client errors (HTTP 4xx) do not open the circuit. |
| Partial writes | The payment, its alert and its audit row are saved in one database transaction. The ML call happens before that transaction starts, so no transaction waits on the network. |
| Money | `BigDecimal` in Java and `NUMERIC(14,2)` in PostgreSQL, never floating point. |
| Traceability | `audit_log` records every decision and every analyst review. |
| Security | BCrypt password hashes, stateless JWT, role checks on alerts, secrets read from environment variables, non-root containers, database and ML service not published. Page sizes are capped at 100. |
| Login throttling | Five failed attempts per lower-cased username (and 20 per client IP) within 15 minutes using atomic Redis counters (`INCR` + `PEXPIRE` Lua script). Falls back to per-instance in-memory throttling with a warning log if Redis is unavailable. |
| Schema changes | Flyway migrations. Hibernate only validates the schema, it never changes it. |

The dashboard keeps its short-lived access JWT in memory only (never `sessionStorage` or `localStorage`) and silently renews it via the hashed, revocable `httpOnly`, `SameSite=Lax` refresh cookie (`Flyway V4`). Set `COOKIE_SECURE=true` when serving over HTTPS.

## Tests and CI

| Suite | Count | Command |
|---|---|---|
| Java unit tests (rules, scoring engine, rule service, ML client with timeout and circuit breaker, login limiter, refresh tokens, stats service, request fingerprint) | 42 | `.\mvnw.cmd test` (from `backend`) |
| Java integration tests against a real PostgreSQL | 18 | `.\mvnw.cmd verify` (from `backend`; database setup below) |
| Python tests (scoring maths, readiness/model info, strict feature validation, chronological split) | 13 | `pytest` (from `ml-service`, after installing `requirements-dev.txt`) |
| Frontend unit tests (risk formatting/thresholds, UTC date range helpers) | 4 | `npm test` (from `frontend`) |

Run the Python tests from PowerShell:

```powershell
Set-Location ml-service
.\.venv\Scripts\Activate.ps1
pip install -r requirements-dev.txt
pytest
```

The integration tests cover registration and login throttling, protected endpoints, input validation, idempotent retries, the alert review flow, the block rule, the velocity rule, and the stats query. In PowerShell, run these steps against a throwaway database:

```powershell
docker run --rm -d --name fraudguard-testdb -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=fraudguard_test -p 5433:5432 postgres:17-alpine
Start-Sleep -Seconds 5
Set-Location backend
$env:TEST_DB_URL = "jdbc:postgresql://localhost:5433/fraudguard_test"
$env:TEST_DB_USER = "postgres"
$env:TEST_DB_PASSWORD = "postgres"
.\mvnw.cmd -B verify
docker stop fraudguard-testdb
```

The integration-test profile defaults to this local URL and credentials if those environment variables are not set. Stop the throwaway container when verification finishes.

GitHub Actions runs four jobs on every push: backend unit and integration tests (with a PostgreSQL service container), ML service tests, frontend lint and build, and a build of all Docker images.

## Configuration

| Name | Where | Purpose |
|---|---|---|
| `DB_PASSWORD` | `.env` | PostgreSQL password |
| `JWT_SECRET` | `.env` | Token signing key, at least 32 characters |
| `SITE_ADDRESS` | `.env` | Public hostname for HTTPS (production file only) |
| `app.auth.login-rate-limit.*` | `backend/src/main/resources/application.properties` | Failed-login limit, lock window, cleanup interval |
| `fraud.*` | `backend/src/main/resources/application.properties` | Amount limit, velocity limit, review and block thresholds |
| `ml.*` | same file | ML service address, timeouts, failure threshold, cool-down |

## Project layout

```
fraudguard/
  backend/        Spring Boot API: auth, account, transaction, alert, audit, rules, ml, stats
  ml-service/     FastAPI scoring service, train.py, simulate.py, saved model, tests
  frontend/       React dashboard and the nginx config used in the container
  docs/           Screenshots
  docker-compose.yml          Local stack
  docker-compose.prod.yml     Adds Caddy for automatic HTTPS on a server
  Caddyfile
  .github/workflows/ci.yml
```

## Deploying to a server

`docker-compose.prod.yml` adds a Caddy reverse proxy that obtains a free HTTPS certificate and removes the published API and dashboard ports, so Caddy is the only public entry point. On a Linux VM with Docker, set `SITE_ADDRESS` to the server's hostname in `.env`, open ports 80 and 443, and run:

```powershell
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build
```

The application is not yet deployed to a public host. On every push to `main`, `.github/workflows/publish-ghcr.yml` builds and pushes pre-built images to GitHub Container Registry (`ghcr.io/sanjay09-dev/fraudguard-backend`, `fraudguard-frontend`, and `fraudguard-ml-service`, tagged with both the commit SHA and `latest`).

## Known limitations and next steps

- The amount limit assumes a single currency. Multi-currency payments would need conversion.
- Analyst decisions are stored as labels, but retraining the model from them is not automated yet.
- The final score is the maximum of the rule and model scores. A learned combination would be better.
- Failed-login throttling uses atomic Redis counters (username + IP) with an in-memory fallback when Redis is unavailable; IP detection uses `remoteAddr` directly until a trusted reverse proxy configuration is added.
- Spring Boot Actuator exposes `/actuator/health` and `ADMIN`-only `/actuator/prometheus`, but no Prometheus/Grafana dashboard stack is bundled yet.
- Load testing (`docs/performance.md`) was run on a single local Docker Compose host at `14.99 iters/s` peak, not yet against a deployed multi-host environment with TLS.

## Author

Built by Sanjay ([@Sanjay09-dev](https://github.com/Sanjay09-dev)).
