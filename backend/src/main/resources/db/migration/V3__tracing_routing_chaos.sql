-- =====================================================================
-- EZ-PAY V3: Distributed Transaction Tracing, Smart Routing Decisions
-- & Gateway Idempotency Tokens
-- =====================================================================

ALTER TABLE payments
    ADD COLUMN IF NOT EXISTS correlation_id   VARCHAR(64),
    ADD COLUMN IF NOT EXISTS request_id       VARCHAR(64),
    ADD COLUMN IF NOT EXISTS routing_decision TEXT;

CREATE INDEX IF NOT EXISTS idx_payments_correlation_id ON payments(correlation_id);

ALTER TABLE payment_attempts
    ADD COLUMN IF NOT EXISTS gateway_idempotency_key VARCHAR(120);

ALTER TABLE outbox_events
    ADD COLUMN IF NOT EXISTS correlation_id VARCHAR(64);

CREATE TABLE IF NOT EXISTS payment_trace_spans (
    id              UUID            PRIMARY KEY,
    payment_id      UUID            NOT NULL REFERENCES payments(id),
    correlation_id  VARCHAR(64),
    stage           VARCHAR(40)     NOT NULL,
    status          VARCHAR(25)     NOT NULL,
    latency_ms      INT             NOT NULL DEFAULT 0,
    detail          VARCHAR(400),
    error           VARCHAR(400),
    occurred_at     TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_trace_spans_payment ON payment_trace_spans(payment_id, occurred_at ASC);
CREATE INDEX IF NOT EXISTS idx_trace_spans_corr ON payment_trace_spans(correlation_id);
