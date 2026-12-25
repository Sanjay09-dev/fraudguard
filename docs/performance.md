# Local payment load test

## Verified results (2026-12-25)

Measured with [payments.js](../loadtest/payments.js) against the local Docker Compose stack (`http://host.docker.internal:8080`), running 4 ramping stages (`2 → 5 → 10 → 15 req/s`, 30 s each, `2m0s` total; `vus_max=10` reported, configured `preAllocatedVUs: 10`, `maxVUs: 60` in `loadtest/payments.js`).

| Metric | Run 1 — Rules-only (`WITH_FEATURES=false`) | Run 2 — ML-enabled (`WITH_FEATURES=true`) | Delta (ML − Rules) |
|---|---:|---:|---:|
| Checks passed | 749/749 (100.00%) | 750/750 (100.00%) | — |
| `http_req_failed` | 0.00% (0/950) | 0.00% (0/951) | — |
| `http_reqs` | 950 (7.808911/s) | 951 (7.841165/s) | — |
| `payment_error_rate` | 0.00% (0/749) | 0.00% (0/750) | — |
| `payment_latency_ms` p(50) | 16.575427 ms | 24.757824 ms | +8.18 ms |
| `payment_latency_ms` p(95) | 35.282697 ms | 46.652005 ms | +11.37 ms |
| `payment_latency_ms` p(99) | 40.563585 ms | 52.943129 ms | +12.38 ms |
| `http_req_duration` p(50) | 15.09 ms | 23.04 ms | +7.95 ms |
| `http_req_duration` p(95) | 32.31 ms | 46.03 ms | +13.72 ms |
| `http_req_duration` p(99) | 40.49 ms | 51.71 ms | +11.22 ms |
| VUs (min / max / `vus_max`) | 0 / 1 / 10 | 0 / 3 / 10 | — |
| Duration | 2m01.7s | 2m01.3s | — |
| Iterations | 749 (6.15671/s) | 750 (6.183884/s) | — |
| Peak arrival rate | 14.99 iters/s | 14.99 iters/s | — |

## Regression thresholds configured in `loadtest/payments.js`

- Payment error rate below 1% — **passed** (0.00% in both runs).
- Payment latency p95 below 100 ms — **passed** (35.28 ms rules-only, 46.65 ms ML-enabled).
- Payment latency p99 below 200 ms — **passed** (40.56 ms rules-only, 52.94 ms ML-enabled).

These are local regression guardrails, not production SLOs.

## Host setup and caveats

- **Single-host local run:** All services (PostgreSQL, FastAPI ML service, Spring Boot backend, and k6 container) ran on the same Windows host over Docker networking, so cross-host network latency, TLS termination (Caddy), and cloud DB jitter are not represented.
- **Unrecorded host specs:** Exact CPU core count, RAM, and Docker Desktop resource limits were not recorded alongside the k6 summary.
- **Synthetic traffic & modest load:** Peak arrival rate was `14.99 iters/s` across 200 freshly created `LT`-prefixed accounts. Higher concurrency, larger table sizes, or skewed hot-account contention were not tested.
- **Cleanup:** After running `loadtest/payments.js`, run [cleanup.sql](../loadtest/cleanup.sql) to remove `LT%`-prefixed accounts and their dependent `transactions`, `alerts`, and `audit_log` rows.
