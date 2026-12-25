# FraudGuard Improvement Audit

## Audit scope

This is a Phase 1 repository audit for the existing FraudGuard implementation.
It covers the README, Java/Spring Boot backend, React frontend, FastAPI ML
service, PostgreSQL/Flyway schema, Docker Compose configuration, CI workflows,
k6 load test, tests, and the December 5, 2026 automated Java AppCAT report.
No credentials or `.env` values are reproduced here.

## Existing architecture

FraudGuard is a three-service application:

- React/Vite frontend served by nginx.
- Spring Boot REST backend using Spring Security, JWT, Spring Data JPA,
  Flyway, and four rule engines.
- Python/FastAPI service serving an XGBoost model trained on the ULB credit
  card dataset.
- PostgreSQL 17 stores users, accounts, transactions, alerts, and audit logs.

The payment flow checks an idempotency key, loads the account, invokes the ML
service outside the database transaction, evaluates rules and the ML score,
then persists the transaction, optional alert, and audit entry in a transaction.

## Existing functionality

- JWT login and BCrypt password hashing.
- Analyst registration and role-aware alert access.
- Account creation and pagination.
- Transaction submission and idempotency replay by key.
- High amount, velocity, foreign country, and new device rules.
- ML fallback with a 500 ms read timeout and circuit breaker behavior.
- Alert review for confirmed fraud or false positive.
- Dashboard totals and seven-day transaction statistics.
- React login, overview, alert, and transaction pages.
- Docker Compose startup with PostgreSQL and service health checks.
- k6 payment load scripts (`docs/performance.md` is currently marked as not yet run).
- Automated unit, integration, rule, ML client, and Python service tests.

## Automated assessment summary

AppCAT completed successfully for the Java application and reported:

- 1 project analyzed.
- 10 issues and 36 incidents.
- 124 total effort points.
- Findings concentrated in database migration, credentials/configuration,
  local-resource access, remote communication, and Spring/Azure readiness.

The AppCAT categories include one hardcoded credential finding, two local
credential findings, nine local-resource-access findings, and nineteen remote
communication findings. These are migration/cloud-readiness indicators and must
be confirmed against the runtime configuration and environment variables
rather than assumed to be production secrets.

## Critical bugs

1. **Idempotency replay compares too few fields.**
   The replay path compares only `accountId` and `amount`. A different merchant,
   currency, country, device, or feature vector can reuse the same key and be
   incorrectly accepted. A SHA-256 request fingerprint and database-backed
   original response/request metadata are required.

2. **Concurrent idempotency handling can lose context.**
   The `UNIQUE` key constraint protects against duplicate rows, but a
   race that violates the constraint performs a lookup and replay. The replay
   is not yet backed by the complete fingerprint and may also race with
   transaction visibility or persistence in unusual database configurations.

3. **ML model availability is weakly separated from readiness.**
   `/health` reports healthy as long as the process responds, even if model
   loading or model state is unavailable. There is no `/ready` or `/model/info`
   endpoint, and prediction startup failures may only be visible in process
   logs.

4. **FastAPI accepts incompatible or unexpected feature names.**
   Pydantic's default behavior ignores unknown request fields inside
   `features`, and prediction currently has no explicit unexpected-feature
   rejection. Missing fields are checked, but the exact schema contract is not
   complete.

## Security weaknesses

- Login throttling is stored in one process's `ConcurrentHashMap`; it is not
  shared across backend instances and can consume memory until scheduled
  eviction. It provides no IP-based limit or Redis atomic counters.
- No refresh-token lifecycle, logout revocation, or server-side session/revocation
  mechanism is implemented.
- JWT bearer authentication is stateless and CSRF is disabled. This is
  compatible with bearer-header authentication but should not be reused as a
  cookie-based design without CSRF protection.
- Every registration creates an `ANALYST`; there is no documented, tested,
  least-privilege admin provisioning workflow.
- Endpoint authorization is broad: alert and audit endpoints require analyst/admin,
  while account and transaction endpoints are authenticated only. Admin-only rules,
  user management, and full audit log browsing do not exist yet.
- Centralized HTTP error handling is not apparent. Spring exceptions may expose
  inconsistent response bodies.
- Request correlation IDs and structured JSON logging are not present.
- Application configuration contains database and JWT values supplied through
  environment variables, which is preferable to source defaults. Existing
  deployment/test configuration should continue to be reviewed for secret
  exposure and cloud parameter handling.
- CORS, cookie security, SQL injection, XSS, and sensitive log handling need
  service-level validation and tests. Parameterized JPA queries and
  server-side escaping reduce common risks, but do not prove end-to-end safety.

## Performance bottlenecks

- Transaction and alert listing use JPA pagination, but dashboard and
  investigation endpoints should be checked with real query plans for large
  histories.
- Existing indexes cover account/time and idempotency key, but decision/time,
  alert/status/time, audit/transaction/time, and other real query patterns need
  measured validation before adding them.
- The login limiter's cleanup task and shared map are process-local.
- The backend circuit breaker state is instance-local and should be treated as
  per-instance resilience behavior.
- The frontend single-chunk JS bundle exceeded Vite's 500 KB warning threshold
  prior to code splitting (exact sizes measured during Phase 3 verification).
- ML inference calls hold no database transaction, which is the correct
  existing design. Timeouts and fallback behavior should remain outside
  transaction boundaries.
- The k6 test scripts exist as a local guardrail, but verified measurements have
  not yet been run and recorded.

## ML methodology issues

- The current model is trained and served on PCA features `V1`-`V28` and
  `Amount`, with `Time`/`Class` excluded from inference. These do not represent
  the application's real merchant, account, country, device, or behaviour
  fields.
- The training pipeline uses chronological fit/validation/test splits and a
  time-series cross-validation frame. It appears to keep the chronological
  test set separate.
- Threshold selection is validation-based, but the model may need clearer
  separation between threshold selection, calibration fitting, model selection,
  and final untouched-test reporting.
- The existing implementation evaluates only logistic regression and XGBoost,
  not random forest. Fold results and variability are limited to selected
  metrics.
- Reported metrics do not include F1, FPR, FNR, Brier score, ROC-AUC in every
  fold, calibration curves, or baseline confidence intervals.
- No probability-calibration metadata or reliability assessment is stored.
- The model bundle stores only model, feature names, and threshold. It does not
  provide a training timestamp, dataset identifier, parameters, schema version,
  calibration data, or rollback metadata.
- `n_jobs=-1` is used during training; inference service threads are reduced
  to one for single-row requests.
- No production drift monitoring or live production accuracy claims exist.

## Missing features

- Database-backed configurable fraud rules and rule audit history.
- Admin rule-management UI and permission matrix.
- Investigation Center with persisted analyst notes, escalation, and
  investigation history.
- Rules Engine, ML Monitoring, user management, audit logs, analytics, and
  settings navigation/pages.
- Transaction search and filtering by merchant, date, amount, country, and risk.
- Detailed transaction investigation view and triggered-rule/model metadata.
- Refresh/logout/revoke strategy and Redis-based login throttling.
- Complete role-based authorization, permission matrix, and authorization tests.
- Central exception/error DTO, correlation IDs, and structured logs.
- FastAPI `/ready`, `/model/info`, strict extra-feature rejection, and richer
  model-loading health semantics.
- Currency-aware transaction rules and validation.
- Fraud-rule, model version, model evaluation, feature history, and idempotency
  fingerprint database entities/migrations.
- Prometheus/Grafana and ML/API/database production metrics.
- Frontend component and API integration tests.
- Redis or comparable multi-instance throttling support.

## Recommended changes

### P0: correctness and security

1. Replace the in-memory login limiter with atomic Redis counters and IP plus
   username limits. Add 429/Retry-After and Redis-failure behavior.
2. Add complete idempotency fingerprints over account, merchant, amount,
   currency, country, device, and feature fields. Store and enforce the
   fingerprint in the database with a new migration.
3. Introduce centralized exception handling and a consistent error DTO.
4. Define and test ADMIN/ANALYST endpoint permissions. Provide secure initial
   admin provisioning separate from public registration.
5. Add request correlation IDs and structured logging without customer secrets.
6. Add refresh/revoke/logout policy or document why short-lived bearer JWT is
   the only supported mechanism.

### P1: fraud and data correctness

1. Move rule definitions and thresholds to database-backed configuration with
   audit history and safe defaults.
2. Add query-plan-reviewed indexes and remove/retain indexes based on measured
   patterns.
3. Introduce currency-aware validation and account/country consistency checks.
4. Add database-backed model versions, evaluation history, and feature schema
   history.
5. Separate idempotent replay data from the mutable transaction response.

### P1: ML correctness

1. Keep the current PCA/XGBoost implementation as a documented legacy baseline.
2. Add a realistic transaction feature pipeline only when suitable labelled
   historical data exists.
3. Add strict FastAPI feature-name validation, `/ready`, `/model/info`, finite
   value checks, model load failure handling, and schema version checks.
4. Add calibration, Brier score, FPR/FNR, fold-level ROC-AUC/F1, and
   model-card metadata.
5. Evaluate random forest and document business-cost threshold selection.
6. Never report synthetic or PCA dataset performance as real-world production
   accuracy.

### P2: frontend and operations

1. Add the Investigation Center, Rules Engine, ML Monitoring, user management,
   audit, analytics, and settings surfaces listed in the product requirements.
2. Add loading, empty, error, confirmation, and toast states consistently.
3. Add role-aware navigation and frontend authorization tests.
4. Add route-level code splitting and reduce the frontend bundle.
5. Add Prometheus/Spring Actuator, JSON logs, Docker resource limits, and
   production monitoring dashboards.
6. Expand k6 to smoke/load/stress/spike/sustained suites and report CPU, memory,
   throughput, and latency percentiles.

## Implementation priorities

| Priority | Phase | Outcome |
|---|---|---|
| P0 | 1-2 | Security, idempotency, correlation, and API error correctness |
| P0 | 2 | Redis multi-instance login throttling and 429 behavior |
| P1 | 3 | Database-backed fraud rules and authorization |
| P1 | 4-5 | Temporal ML validation, strict schema, model metadata, readiness |
| P1 | 6 | PostgreSQL constraints, indexes, audit and model history |
| P2 | 7 | Complete React investigation and management surfaces |
| P2 | 8-9 | Observability, Docker/CI hardening, k6 and load baselines |
| P2 | 10 | Documentation and release verification |

## Verification status

Historical December 5, 2026 figures have been cleared pending re-verification in
the current session (Maven tests, pytest, ESLint, frontend build, and Docker
Compose health). AppCAT report artifact is present at
`.github/modernize/assessment/reports/report-20261205170037/report.json` from
the December 5, 2026 run (not re-run in this session).

## Known limitations

- The app is a working local/demo implementation, not yet a complete
  production system.
- Redis is not configured, so login throttling is not multi-instance safe.
- Fraud rules are properties/in-code rather than database-admin configurable.
- The PCA/XGBoost model is not a realistic model for live application fields.
- Live model drift and production accuracy are not measured.
- Load tests (`docs/performance.md`) have not yet been run or measured.
- The frontend does not yet expose the complete navigation and investigation
  product surface described in the modernization requirements.
