-- Remove synthetic load-test data created by loadtest/payments.js (LT-prefixed accounts).
-- Safe to run repeatedly; leaves demo (SIM*) and real analyst accounts untouched.

BEGIN;

DELETE FROM audit_log
WHERE transaction_id IN (
    SELECT t.id
    FROM transactions t
    JOIN accounts a ON a.id = t.account_id
    WHERE a.account_number LIKE 'LT%'
);

DELETE FROM alerts
WHERE transaction_id IN (
    SELECT t.id
    FROM transactions t
    JOIN accounts a ON a.id = t.account_id
    WHERE a.account_number LIKE 'LT%'
);

DELETE FROM transactions
WHERE account_id IN (
    SELECT id
    FROM accounts
    WHERE account_number LIKE 'LT%'
);

DELETE FROM accounts
WHERE account_number LIKE 'LT%';

COMMIT;
