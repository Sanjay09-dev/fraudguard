# Local payment load test

## Load test status: not yet run

No verified k6 measurements are recorded yet. Earlier numbers have been removed pending a fresh, reproducible run against the local Docker Compose stack.

Once k6 runs are executed locally (rules-only and ML-enabled via `loadtest/payments.js`), this document will be updated with the measured output, test host details, and caveats.

## Regression thresholds configured in `loadtest/payments.js`

- Payment error rate below 1%.
- Payment latency p95 below 100 ms.
- Payment latency p99 below 200 ms.

These are local regression guardrails, not production SLOs.
