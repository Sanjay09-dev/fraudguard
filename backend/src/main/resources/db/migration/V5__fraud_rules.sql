CREATE TABLE fraud_rules (
    code            VARCHAR(40)   PRIMARY KEY,
    enabled         BOOLEAN       NOT NULL DEFAULT true,
    weight          NUMERIC(5,4)  NOT NULL CHECK (weight >= 0 AND weight <= 1),
    threshold_value NUMERIC(14,2),
    description     VARCHAR(200)  NOT NULL,
    updated_by      VARCHAR(50),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE fraud_rule_audit (
    id         BIGSERIAL PRIMARY KEY,
    rule_code  VARCHAR(40) NOT NULL REFERENCES fraud_rules(code),
    changed_by VARCHAR(50) NOT NULL,
    details    TEXT        NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_fraud_rule_audit_time ON fraud_rule_audit(changed_at DESC);

INSERT INTO fraud_rules (code, enabled, weight, threshold_value, description, updated_by) VALUES
    ('HIGH_AMOUNT',     true, 0.5000, 50000.00, 'Triggers when payment amount meets or exceeds the configured limit', 'system'),
    ('VELOCITY',        true, 0.6000,     5.00, 'Triggers when prior payments from the account in 60s meet or exceed the limit', 'system'),
    ('FOREIGN_COUNTRY', true, 0.3500,     NULL, 'Triggers when payment country differs from the account home country', 'system'),
    ('NEW_DEVICE',      true, 0.2500,     NULL, 'Triggers when an account with prior history uses an unseen device', 'system');
