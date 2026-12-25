# FraudGuard — 3-Minute Demo Script

Goal: walk a recruiter or engineer through the live system in ~3 minutes, showing real-time scoring, analyst workflow, auditability, and graceful degradation when the ML service goes down.

## Before you hit record
1. Start the stack and confirm all containers are healthy:
   ```powershell
   docker compose up -d
   docker compose ps
   ```
2. Open `http://localhost:3000` in Chrome (1440×900) and confirm your analyst user exists.
3. Have a PowerShell terminal ready at `D:\Fraudguard` with `ml-service\.venv` set up.
4. Keep `.env` and passwords off-screen (use `getpass` or pre-typed commands without printing tokens).

---

## Segment 1 — Login & Architecture (0:00 – 0:25)
- **Show:** `http://localhost:3000` login screen (highlight the default decision thresholds panel: `< 0.40` Approve, `0.40–0.79` Review, `≥ 0.80` Block).
- **Say:** "FraudGuard scores payments in real time using four Java rules and a FastAPI XGBoost model, taking the higher of the two scores. All state persists in PostgreSQL via Flyway migrations."
- **Action:** Sign in with your assigned analyst account (`demo2`).

## Segment 2 — Live Simulator Traffic (0:25 – 1:00)
- **Show:** Terminal running a quick replay batch:
  ```powershell
  D:\Fraudguard\ml-service\.venv\Scripts\python.exe D:\Fraudguard\ml-service\simulate.py --base http://127.0.0.1:8080 --user demo2 --normal 40 --fraud 10 --accounts 10 --delay 0.05
  ```
- **Say:** "This replays rows from the public ULB credit card fraud dataset through `POST /api/transactions` with unique `Idempotency-Key` headers. Because the simulator replays some training rows, it is strictly a live traffic demo—not an evaluation."
- **Action:** Switch to the **Overview** tab and refresh; point out the KPI strip, the distinction between `Review decisions` and `open alert records`, and the `Daily payment activity` chart.

## Segment 3 — Alert Review & Transactions (1:00 – 2:00)
- **Show:** Click **Alerts** in the sidebar.
- **Say:** "Every `REVIEW` or `BLOCK` transaction creates one alert atomically alongside the payment and audit row. Analysts can confirm fraud or mark a false positive."
- **Action:** Resolve one `OPEN` alert (`Confirm fraud` or `Mark as false positive`). Point out that it moves out of the `Open` queue and is persisted with reviewer and timestamp.
- **Show:** Click **Transactions** in the sidebar, toggle decision filters (`Needs review`, `Approved`), and show a row with both `Risk` and `Model` scores visible.

## Segment 4 — ML Fallback & Circuit Breaker (2:00 – 3:00)
- **Show:** Run these commands one at a time in PowerShell:
  ```powershell
  docker compose stop ml-service
  ```
  ```powershell
  D:\Fraudguard\ml-service\.venv\Scripts\python.exe D:\Fraudguard\ml-service\simulate.py --base http://127.0.0.1:8080 --user demo2 --normal 5 --fraud 5 --delay 0.2
  ```
  ```powershell
  docker compose logs backend | Select-String -Pattern "circuit"
  ```
- **Say:** "Even with the ML container stopped, every payment still returns HTTP 201 instead of failing. After 3 consecutive failures, the circuit breaker skips ML calls for 30 seconds, logs `ML circuit open ... using rules only`, and stamps `ML unavailable, rules only` on the transaction reason."
- **Show:** Refresh **Transactions** to display the `ML unavailable, rules only` reason string on the newly scored rows, then restore the service:
  ```powershell
  docker compose start ml-service
  ```
- **Close:** "Full code, tests, CI, and chronological ML evaluation live at `github.com/Sanjay09-dev/fraudguard`."
