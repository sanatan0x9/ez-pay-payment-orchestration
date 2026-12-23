-- =====================================================================
-- EZ-PAY V1 Initial Schema (PostgreSQL 16)
-- All monetary amounts strictly stored in paise (BIGINT).
-- Double-entry ledger tables are append-only + deferred balance check.
-- =====================================================================

CREATE TABLE users (
    id              UUID            PRIMARY KEY,
    email           VARCHAR(255)    NOT NULL UNIQUE,
    password_hash   VARCHAR(255)    NOT NULL,
    full_name       VARCHAR(150)    NOT NULL,
    phone           VARCHAR(20),
    upi_handle      VARCHAR(100)    UNIQUE,
    role            VARCHAR(20)     NOT NULL CHECK (role IN ('USER', 'ADMIN')),
    active          BOOLEAN         NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE TABLE wallets (
    id              UUID            PRIMARY KEY,
    owner_user_id   UUID            REFERENCES users(id),
    wallet_type     VARCHAR(30)     NOT NULL CHECK (wallet_type IN (
                        'USER',
                        'SYSTEM_CLEARING',
                        'SYSTEM_ESCROW',
                        'SYSTEM_SETTLEMENT',
                        'SYSTEM_FEE'
                    )),
    currency        VARCHAR(3)         NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    label           VARCHAR(120)    NOT NULL,
    balance_paise   BIGINT          NOT NULL DEFAULT 0,
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'FROZEN')),
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_user_wallet_non_negative CHECK (wallet_type <> 'USER' OR balance_paise >= 0),
    CONSTRAINT chk_user_wallet_owner CHECK (
        (wallet_type = 'USER' AND owner_user_id IS NOT NULL)
        OR (wallet_type <> 'USER' AND owner_user_id IS NULL)
    )
);

CREATE INDEX idx_wallets_owner ON wallets(owner_user_id);
CREATE INDEX idx_wallets_type_currency ON wallets(wallet_type, currency);

CREATE TABLE journal_entries (
    id                  UUID            PRIMARY KEY,
    reference_type      VARCHAR(40)     NOT NULL CHECK (reference_type IN (
                            'DEPOSIT',
                            'WITHDRAWAL',
                            'TRANSFER',
                            'PAYMENT_RESERVE',
                            'PAYMENT_CAPTURE',
                            'PAYMENT_RELEASE',
                            'REFUND',
                            'SEED'
                        )),
    reference_id        UUID            NOT NULL,
    currency            VARCHAR(3)         NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    description         VARCHAR(300)    NOT NULL,
    created_by_user_id  UUID,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_journal_entries_ref ON journal_entries(reference_type, reference_id);
CREATE INDEX idx_journal_entries_created_at ON journal_entries(created_at DESC);

CREATE TABLE ledger_entries (
    id                  UUID            PRIMARY KEY,
    journal_entry_id    UUID            NOT NULL REFERENCES journal_entries(id),
    wallet_id           UUID            NOT NULL REFERENCES wallets(id),
    direction           VARCHAR(6)      NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount_paise        BIGINT          NOT NULL CHECK (amount_paise > 0),
    currency            VARCHAR(3)         NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    balance_after_paise BIGINT          NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_ledger_entries_journal ON ledger_entries(journal_entry_id);
CREATE INDEX idx_ledger_entries_wallet_created ON ledger_entries(wallet_id, created_at DESC);

-- Append-only guard for journal_entries & ledger_entries
CREATE OR REPLACE FUNCTION fn_forbid_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Ledger table % is append-only; % is prohibited', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_journal_entries_immutable
    BEFORE UPDATE OR DELETE ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION fn_forbid_ledger_mutation();

CREATE TRIGGER trg_ledger_entries_immutable
    BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW EXECUTE FUNCTION fn_forbid_ledger_mutation();

-- Deferred invariant check: every journal entry must balance SUM(DEBIT) == SUM(CREDIT)
CREATE OR REPLACE FUNCTION fn_verify_journal_balanced()
RETURNS TRIGGER AS $$
DECLARE
    v_debits    BIGINT;
    v_credits   BIGINT;
    v_count     INT;
BEGIN
    SELECT
        COALESCE(SUM(CASE WHEN direction = 'DEBIT'  THEN amount_paise ELSE 0 END), 0),
        COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount_paise ELSE 0 END), 0),
        COUNT(*)
    INTO v_debits, v_credits, v_count
    FROM ledger_entries
    WHERE journal_entry_id = NEW.journal_entry_id;

    IF v_count < 2 OR v_debits <> v_credits THEN
        RAISE EXCEPTION 'Journal entry % is unbalanced: count=%, debits=%, credits=%',
            NEW.journal_entry_id, v_count, v_debits, v_credits;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE CONSTRAINT TRIGGER trg_ledger_entry_balanced
    AFTER INSERT ON ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION fn_verify_journal_balanced();

CREATE TABLE transfers (
    id                      UUID            PRIMARY KEY,
    source_wallet_id        UUID            NOT NULL REFERENCES wallets(id),
    target_wallet_id        UUID            NOT NULL REFERENCES wallets(id),
    initiated_by_user_id    UUID            NOT NULL REFERENCES users(id),
    amount_paise            BIGINT          NOT NULL CHECK (amount_paise > 0),
    currency                VARCHAR(3)         NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    status                  VARCHAR(20)     NOT NULL CHECK (status IN ('COMPLETED', 'FAILED')),
    note                    VARCHAR(255),
    journal_entry_id        UUID            REFERENCES journal_entries(id),
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_transfer_no_self CHECK (source_wallet_id <> target_wallet_id)
);

CREATE INDEX idx_transfers_source ON transfers(source_wallet_id, created_at DESC);
CREATE INDEX idx_transfers_target ON transfers(target_wallet_id, created_at DESC);
CREATE INDEX idx_transfers_user ON transfers(initiated_by_user_id, created_at DESC);

CREATE TABLE gateway_configs (
    gateway_code            VARCHAR(40)     PRIMARY KEY,
    display_name            VARCHAR(100)    NOT NULL,
    priority                INT             NOT NULL CHECK (priority > 0),
    fee_bps                 INT             NOT NULL CHECK (fee_bps >= 0 AND fee_bps <= 10000),
    supported_methods       VARCHAR(120)    NOT NULL,
    enabled                 BOOLEAN         NOT NULL DEFAULT TRUE,
    chaos_mode              VARCHAR(30)     NOT NULL DEFAULT 'NORMAL' CHECK (chaos_mode IN (
                                'NORMAL',
                                'PENDING_ASYNC',
                                'TIMEOUT',
                                'SERVER_ERROR',
                                'DECLINED'
                            )),
    simulated_latency_ms    INT             NOT NULL DEFAULT 120 CHECK (simulated_latency_ms >= 0 AND simulated_latency_ms <= 5000),
    updated_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE TABLE payments (
    id                      UUID            PRIMARY KEY,
    merchant_ref            VARCHAR(100)    NOT NULL,
    merchant_name           VARCHAR(150)    NOT NULL,
    user_id                 UUID            NOT NULL REFERENCES users(id),
    source_wallet_id        UUID            NOT NULL REFERENCES wallets(id),
    amount_paise            BIGINT          NOT NULL CHECK (amount_paise > 0),
    captured_paise          BIGINT          NOT NULL DEFAULT 0 CHECK (captured_paise >= 0),
    refunded_paise          BIGINT          NOT NULL DEFAULT 0 CHECK (refunded_paise >= 0),
    fee_paise               BIGINT          NOT NULL DEFAULT 0 CHECK (fee_paise >= 0),
    refunded_fee_paise      BIGINT          NOT NULL DEFAULT 0 CHECK (refunded_fee_paise >= 0),
    currency                VARCHAR(3)         NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    payment_method          VARCHAR(20)     NOT NULL CHECK (payment_method IN ('UPI', 'CARD', 'NETBANKING')),
    upi_vpa                 VARCHAR(120),
    status                  VARCHAR(25)     NOT NULL CHECK (status IN (
                                'INITIATED',
                                'PENDING_GATEWAY',
                                'SUCCEEDED',
                                'FAILED',
                                'PARTIALLY_REFUNDED',
                                'REFUNDED'
                            )),
    selected_gateway        VARCHAR(40),
    gateway_reference       VARCHAR(120),
    failure_code            VARCHAR(60),
    failure_message         VARCHAR(300),
    requested_chaos_mode    VARCHAR(30),
    reserve_journal_id      UUID            REFERENCES journal_entries(id),
    settlement_journal_id   UUID            REFERENCES journal_entries(id),
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_refund_within_captured CHECK (refunded_paise <= captured_paise),
    CONSTRAINT chk_refund_fee_within_fee CHECK (refunded_fee_paise <= fee_paise)
);

CREATE INDEX idx_payments_user_created ON payments(user_id, created_at DESC);
CREATE INDEX idx_payments_status ON payments(status);
CREATE INDEX idx_payments_gateway_ref ON payments(gateway_reference);

CREATE TABLE payment_attempts (
    id                  UUID            PRIMARY KEY,
    payment_id          UUID            NOT NULL REFERENCES payments(id),
    attempt_number      INT             NOT NULL CHECK (attempt_number > 0),
    gateway_code        VARCHAR(40)     NOT NULL,
    status              VARCHAR(25)     NOT NULL CHECK (status IN (
                            'SUCCEEDED',
                            'PENDING',
                            'RETRYABLE_FAILURE',
                            'DECLINED'
                        )),
    retryable           BOOLEAN         NOT NULL,
    latency_ms          INT             NOT NULL CHECK (latency_ms >= 0),
    gateway_reference   VARCHAR(120),
    error_code          VARCHAR(60),
    error_message       VARCHAR(300),
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    UNIQUE (payment_id, attempt_number)
);

CREATE INDEX idx_payment_attempts_payment ON payment_attempts(payment_id, attempt_number);

CREATE TABLE refunds (
    id                      UUID            PRIMARY KEY,
    payment_id              UUID            NOT NULL REFERENCES payments(id),
    requested_by_user_id    UUID            NOT NULL REFERENCES users(id),
    amount_paise            BIGINT          NOT NULL CHECK (amount_paise > 0),
    fee_refund_paise        BIGINT          NOT NULL DEFAULT 0 CHECK (fee_refund_paise >= 0),
    settlement_refund_paise BIGINT          NOT NULL DEFAULT 0 CHECK (settlement_refund_paise >= 0),
    reason                  VARCHAR(255),
    status                  VARCHAR(20)     NOT NULL CHECK (status IN ('COMPLETED', 'FAILED')),
    journal_entry_id        UUID            REFERENCES journal_entries(id),
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_refunds_payment ON refunds(payment_id, created_at DESC);

CREATE TABLE idempotency_keys (
    id                  UUID            PRIMARY KEY,
    user_id             UUID            NOT NULL,
    endpoint            VARCHAR(128)    NOT NULL,
    idempotency_key     VARCHAR(128)    NOT NULL,
    request_hash        VARCHAR(64)     NOT NULL CHECK (char_length(request_hash) = 64),
    status              VARCHAR(20)     NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    response_status     INT,
    response_body       TEXT,
    content_type        VARCHAR(100),
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    expires_at          TIMESTAMPTZ     NOT NULL,
    UNIQUE (user_id, endpoint, idempotency_key)
);

CREATE INDEX idx_idempotency_expires ON idempotency_keys(expires_at);

CREATE TABLE webhook_events (
    id                  UUID            PRIMARY KEY,
    gateway_code        VARCHAR(40)     NOT NULL,
    gateway_event_id    VARCHAR(120)    NOT NULL,
    payment_id          UUID,
    event_type          VARCHAR(60)     NOT NULL,
    payload             TEXT            NOT NULL,
    signature_header    VARCHAR(255)    NOT NULL,
    signature_valid     BOOLEAN         NOT NULL,
    status              VARCHAR(25)     NOT NULL CHECK (status IN ('PROCESSED', 'DUPLICATE', 'IGNORED', 'REJECTED')),
    error_message       VARCHAR(300),
    event_timestamp     TIMESTAMPTZ,
    received_at         TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    processed_at        TIMESTAMPTZ,
    UNIQUE (gateway_code, gateway_event_id)
);

CREATE INDEX idx_webhook_events_received ON webhook_events(received_at DESC);

CREATE TABLE outbox_events (
    id              UUID            PRIMARY KEY,
    aggregate_type  VARCHAR(40)     NOT NULL,
    aggregate_id    UUID            NOT NULL,
    event_type      VARCHAR(60)     NOT NULL,
    topic           VARCHAR(120)    NOT NULL,
    partition_key   VARCHAR(100)    NOT NULL,
    payload         TEXT            NOT NULL,
    status          VARCHAR(20)     NOT NULL CHECK (status IN ('PENDING', 'PROCESSING', 'PUBLISHED', 'FAILED')),
    retry_count     INT             NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    last_error      VARCHAR(500),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    published_at    TIMESTAMPTZ
);

CREATE INDEX idx_outbox_pending ON outbox_events(status, next_attempt_at, created_at);

CREATE TABLE processed_events (
    event_id        UUID            PRIMARY KEY,
    event_type      VARCHAR(60)     NOT NULL,
    consumer_group  VARCHAR(100)    NOT NULL,
    processed_at    TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE TABLE dead_letter_records (
    id              UUID            PRIMARY KEY,
    original_topic  VARCHAR(120)    NOT NULL,
    dlt_topic       VARCHAR(120)    NOT NULL,
    event_key       VARCHAR(120),
    payload         TEXT            NOT NULL,
    error_message   VARCHAR(500),
    failed_at       TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_dlt_failed_at ON dead_letter_records(failed_at DESC);

CREATE TABLE audit_logs (
    id              UUID            PRIMARY KEY,
    actor_user_id   UUID,
    actor_email     VARCHAR(255),
    action          VARCHAR(80)     NOT NULL,
    resource_type   VARCHAR(60)     NOT NULL,
    resource_id     VARCHAR(120),
    details         TEXT,
    trace_id        VARCHAR(64),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_logs_created ON audit_logs(created_at DESC);
