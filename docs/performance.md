# Local payment load test

This is a repeatable local latency check for the transaction API, not a
production capacity benchmark or an availability SLO.

## Test setup

- Measured: 2026-12-05.
- Host: Windows 11 Home Single Language (build 26300), Intel Core i5-12450H
  (8 cores / 12 logical processors).
- Docker Engine: 29.9.3; Docker reports 12 CPUs and 8,166,981,632 bytes of
  memory.
- k6: 2.4.0 (`grafana/k6` image).
- Application: local Docker Compose stack; backend on port 8080, PostgreSQL
  and ML service on the private Compose network.
- Load shape: one `ramping-arrival-rate` scenario, starting at 1 iteration/s
  and ramping through 2, 5, 10, and 15 iterations/s over four 30-second
  stages. The script allows up to 60 VUs.
- Each run created 200 accounts during setup and then submitted 749
  transactions. The test data remains in the local database; repeated runs
  create additional records.

## Results

| Mode | Transactions | Checks passed | HTTP failures | Payment error rate | Payment latency p50 | p95 | p99 |
|---|---:|---:|---:|---:|---:|---:|---:|
| Rules only | 749 | 749/749 | 0/950 | 0.00% | 20.52 ms | 43.60 ms | 46.61 ms |
| ML enabled | 749 | 749/749 | 0/950 | 0.00% | 23.85 ms | 46.12 ms | 90.16 ms |

The HTTP request totals include setup traffic (login and account creation) as
well as payment requests. Payment latency is measured around the transaction
POST. The highest observed VU count was 1 in both runs; the configured VU
ceiling was not approached.

## Regression thresholds

The script currently applies these initial local guardrails:

- Payment error rate below 1%.
- Payment latency p95 below 100 ms.
- Payment latency p99 below 200 ms.

These are deliberately above the single-run observations and are intended to
catch large regressions on this same local setup. Re-run the test several
times before treating them as stable baselines; they are not production SLOs.

## Reproduce

Start the local Compose stack and create a dedicated local test user first.
The test user needs permission to create accounts and submit transactions.
The load script creates 200 accounts per run, so use a disposable local
database if you do not want those records retained.

The optional ML-enabled mode reads `loadtest/sample-features.json`. Generate
that ignored local file from the public dataset before an ML-enabled run:

```powershell
python loadtest\make_sample_features.py
docker pull grafana/k6
$env:K6_USER = "loadtest1"
$securePassword = Read-Host "Test account password" -AsSecureString
$env:K6_PASSWORD = [System.Net.NetworkCredential]::new("", $securePassword).Password
```

Run either mode from the repository root:

```powershell
docker run --rm -i -v "$($PWD.Path)\loadtest:/scripts:ro" `
  -e BASE_URL=http://host.docker.internal:8080 `
  -e K6_USER -e K6_PASSWORD -e WITH_FEATURES=false `
  grafana/k6 run /scripts/payments.js
```

Change `WITH_FEATURES=false` to `WITH_FEATURES=true` for ML-enabled requests.
The sample contains 20 vectors (16 legitimate and 4 fraud) with only `V1`–`V28`
and `Amount`; `Class` and `Time` are not sent to the API. Some vectors may
overlap the model's training data, so the ML-enabled run measures request
latency only and says nothing about model accuracy.

Clear the process environment variables when finished:

```powershell
Remove-Item Env:\K6_USER
Remove-Item Env:\K6_PASSWORD
```
