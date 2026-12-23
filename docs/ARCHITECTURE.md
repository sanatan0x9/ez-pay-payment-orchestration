# EZ-PAY Architecture

> **PAYMENTS MADE SIMPLE. INFRASTRUCTURE MADE SMART.**

---

## 1. System Topology (Local / CI vs. Vercel Serverless Demo)

```mermaid
flowchart LR
    CLIENT["Browser / Playwright / API Client"] --> FE["Next.js 15 App Router\n(TypeScript, Tailwind)"]
    FE -->|"Same-origin /api/* rewrites\n(JWT + Idempotency-Key + X-Correlation-Id)"| API["Spring Boot 3.4 API\n(Java 21 LTS Container)"]
    API -->|"Atomic Lua Rate Limit"| REDIS[("Redis 7 / Upstash TLS")]
    API -->|"ACID Double-Entry Ledger\nIdempotency + Trace Spans + Outbox"| PG[("PostgreSQL 16 / Neon SSL")]
    API -->|"Smart Router + Circuit Breaker\nUpstream Idempotency Token"| ALPHA["GATEWAY_UPI_ALPHA\n(Simulated)"]
    API -->|"Auto-Failover Rail"| BETA["GATEWAY_PAY_BETA\n(Simulated)"]
    ALPHA -.->|"HMAC-SHA256 Webhook\n{X-Timestamp}.{rawBody}"| API
    OUTBOX["OutboxPublisherJob\nFOR UPDATE SKIP LOCKED"] -->|"Poll (local/CI)"| PG
    OUTBOX -->|"ACTIVE mode"| KAFKA["Apache Kafka 3.8\n(KRaft Mode)"]
    KAFKA --> CONS["DomainEventConsumer\nprocessed_events + ezpay.events.DLT"]
```

- **Local / CI (`docker-compose.yml`):** Full stack with PostgreSQL 16, Redis 7, and Apache Kafka 3.8 (KRaft). `kafkaMode = ACTIVE`.
- **Vercel Live (`application-vercel.yml`):** Isolated Neon Postgres (`sslmode=require`, Hikari pool size 5) + Upstash Redis (`rediss://` TLS) + Vercel Container Runtime (`backend/Dockerfile.vercel`, 2 GB / 1 vCPU). `EZPAY_KAFKA_ENABLED=false` (`kafkaMode = OUTBOX_STORED_ONLY` — events persist durably in PostgreSQL `outbox_events` with no broken broker connections).

---

## 2. Payment Lifecycle, Smart Failover & Tracing

```mermaid
stateDiagram-v2
    [*] --> INITIATED
    INITIATED --> PENDING_GATEWAY: Reserve Escrow (DR user / CR SYSTEM_ESCROW)
    PENDING_GATEWAY --> SUCCEEDED: Gateway OK or HMAC Webhook SUCCEEDED\n(DR SYSTEM_ESCROW / CR SETTLEMENT + FEE)
    PENDING_GATEWAY --> FAILED: Non-retryable DECLINE or all rails failed\n(DR SYSTEM_ESCROW / CR user)
    SUCCEEDED --> PARTIALLY_REFUNDED: Refund < captured_paise
    SUCCEEDED --> REFUNDED: Refund == captured_paise
    PARTIALLY_REFUNDED --> PARTIALLY_REFUNDED: Partial Refund
    PARTIALLY_REFUNDED --> REFUNDED: Final Refund (fee unwinds to 0)
    FAILED --> [*]
    REFUNDED --> [*]
```

Every payment records chronological `payment_trace_spans` tied to `X-Correlation-Id` and `X-Request-Id`:
`API_RECEIVED → IDEMPOTENCY_CHECK → ROUTER_DECISION → ESCROW_RESERVE → OUTBOX_ENQUEUED → GATEWAY_ATTEMPT (1..N) → LEDGER_SETTLEMENT | LEDGER_RELEASE → WEBHOOK_SETTLED (optional) → REFUND_COMPLETED (optional)`.

---

## 3. Double-Entry Ledger Flow

```mermaid
flowchart TB
    DEP["Deposit ₹1,000"] -->|"DR SYSTEM_CLEARING\nCR User Wallet"| JE1["journal_entries\n(append-only)"]
    TX["P2P Transfer ₹250"] -->|"Lock min(id), max(id) FOR UPDATE\nDR Source / CR Target"| JE2["journal_entries\n(append-only)"]
    RES["Payment Reserve ₹100"] -->|"DR User Wallet\nCR SYSTEM_ESCROW"| JE3["journal_entries\n(append-only)"]
    CAP["Payment Capture ₹100\n(1.50% fee)"] -->|"DR SYSTEM_ESCROW ₹100\nCR SYSTEM_SETTLEMENT ₹98.50\nCR SYSTEM_FEE ₹1.50"| JE4["journal_entries\n(append-only)"]
    REF["Full Refund ₹100"] -->|"DR SYSTEM_SETTLEMENT ₹98.50\nDR SYSTEM_FEE ₹1.50\nCR User Wallet ₹100"| JE5["journal_entries\n(append-only)"]
    JE1 & JE2 & JE3 & JE4 & JE5 --> TRG["PostgreSQL Triggers:\n1. Immutability (block UPDATE/DELETE)\n2. Deferred balance check (SUM DR == SUM CR)"]
```

---

## 4. Transactional Outbox & Kafka Recovery

```mermaid
sequenceDiagram
    participant API as PaymentOrchestrationService
    participant PG as PostgreSQL (Single ACID Tx)
    participant PUB as OutboxPublisherJob
    participant K as Kafka (KRaft)
    participant C as DomainEventConsumer

    API->>PG: INSERT journal_entries + ledger_entries
    API->>PG: INSERT outbox_events (status=PENDING)
    PG-->>API: COMMIT (both or neither!)
    loop Every 1s (unless paused/disabled)
        PUB->>PG: SELECT ... FOR UPDATE SKIP LOCKED
        alt Broker Available
            PUB->>K: send(topic, aggregateId, payload)
            K-->>PUB: ack
            PUB->>PG: UPDATE status=PUBLISHED
            K->>C: deliver record
            C->>PG: INSERT processed_events (event_id PK)
        else Broker Outage / Chaos Pause
            Note over PG: Events remain durably PENDING — 0 data loss
        end
    end
```
