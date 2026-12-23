# EZ-PAY Engineering Decisions & Interview Defense

Every answer below references the actual classes, tables, and SQL constraints in this repository.

---

## Core Architecture Trade-Offs

### 1. Why PostgreSQL over MongoDB?
Financial balances require multi-row **ACID transactions**, row-level pessimistic locking (`SELECT ... FOR UPDATE`), relational foreign keys, `CHECK` constraints, and database-level triggers:
- `wallets` enforces `CHECK (wallet_type <> 'USER' OR balance_paise >= 0)`.
- `payments` enforces `CHECK (refunded_paise <= captured_paise)` and `CHECK (refunded_fee_paise <= fee_paise)`.
- `fn_forbid_ledger_mutation()` blocks any `UPDATE`/`DELETE` on `journal_entries` and `ledger_entries`.
- `fn_verify_journal_balanced()` (`DEFERRABLE INITIALLY DEFERRED`) blocks any unbalanced commit where `SUM(DEBIT) != SUM(CREDIT)`.
- `idempotency_keys` enforces `UNIQUE (user_id, endpoint, idempotency_key)` directly inside the committing transaction boundary.

### 2. Why Redis (and NOT as Source of Truth)?
Redis (`RateLimitFilter`) handles ephemeral, high-churn **atomic fixed-window rate limiting** via a Lua `INCR` + `EXPIRE` script. Redis is **never** trusted for balances or idempotency truth because cache eviction, failover, or temporary disconnection could cause silent overdrafts or duplicate charges. If Redis is temporarily unavailable, EZ-PAY fails open for rate limiting while PostgreSQL continues guaranteeing financial correctness.

### 3. Why Apache Kafka (KRaft)?
Domain events (`PAYMENT_CREATED`, `PAYMENT_SUCCEEDED`, `PAYMENT_FAILED`, `REFUND_COMPLETED`, `TRANSFER_COMPLETED`, `WALLET_CREDITED`) decouple financial commits from downstream consumers (notifications, analytics, merchant webhooks, fraud pipelines). Partitioning by `aggregateId` preserves per-payment ordering. `DefaultErrorHandler` with `FixedBackOff(500L, 2L)` and `DeadLetterPublishingRecoverer` prevents poison-pill infinite loops by routing failures to `ezpay.events.DLT` (persisted in `dead_letter_records`).

### 4. Why Transactional Outbox?
Calling `kafkaTemplate.send()` inside a DB `@Transactional` method creates a **dual-write bug**: Kafka could publish an event for a rolled-back transaction, or crash right after DB commit without publishing. `OutboxService.enqueue()` writes `outbox_events` in the **exact same PostgreSQL transaction** as `LedgerService.postJournal()`. `OutboxPublisherJob` claims ready rows using `FOR UPDATE SKIP LOCKED`, supports exponential backoff (`2^retryCount`, capped at 60s), and safely buffers events during broker outages.

### 5. How Double-Spending & Deadlocks Are Prevented
1. **Upfront ordered pessimistic locking:** `WalletService`, `TransferService`, and `PaymentOrchestrationService` call `WalletRepository.findAllByIdInForUpdateOrdered(...)` (`ORDER BY w.id ASC` + `PESSIMISTIC_WRITE`) **before** reading unlocked wallet entities—eliminating both AB-BA deadlocks and Hibernate L1 `upgradeLockMode` optimistic-lock races.
2. **Integer-only arithmetic:** All money is `BIGINT` in PostgreSQL and `long` in Java (paise). Zero `float`/`double` exists anywhere in money logic.
3. **Database-backed idempotency:** `IdempotencyService.begin()` claims `UNIQUE (user_id, endpoint, idempotency_key)` in a `REQUIRES_NEW` transaction with canonical SHA-256 request hashing. Completion updates `status = 'COMPLETED'` atomically inside the business commit.

### 6. Known Limitations (Honest Assessment)
- **Vercel Live Mode (`OUTBOX_STORED_ONLY`):** Hobby Containers scale to zero after 5 minutes idle and cannot host a persistent Kafka broker. In `application-vercel.yml`, `EZPAY_KAFKA_ENABLED=false`; `outbox_events` still commit durably in Neon PostgreSQL ready for a future external Kafka worker (e.g. Confluent/Upstash Kafka via SASL_SSL).
- **Scale-to-Zero Cold Starts:** First request after idle on Vercel Container runtime incurs JVM + Hikari + Neon wake-up latency.
- **Simulated Gateways:** `GATEWAY_UPI_ALPHA` and `GATEWAY_PAY_BETA` are realistic stateful mock adapters (latency, chaos modes, circuit breakers, upstream idempotency cache), not live NPCI/UPI rails.
- **In-Memory Circuit Breaker & Gateway Idempotency Cache:** `CircuitBreakerRegistry` and `AbstractMockGatewayAdapter.idempotencyCache` are per-JVM; a multi-instance production deployment would back them with Redis or durable gateway state.

---

## Interview Defense Q&A (Mapped to Real EZ-PAY Code)

### Q1: Gateway succeeds, but the app crashes before updating the DB. What happens?
In `PaymentOrchestrationService.initiatePayment()`:
1. **Phase 1** commits the payment as `PENDING_GATEWAY` and moves funds into `SYSTEM_ESCROW` *before* calling the gateway—no DB lock is held during the network call.
2. Every gateway call carries a deterministic `gatewayIdempotencyKey` (`"ezpay-pay-" + paymentId`).
3. If the JVM crashes between Phase 2 and Phase 3, funds remain safely accounted for in `SYSTEM_ESCROW` (balanced journal), never vanished or double-deducted.
4. When the gateway retries its signed async callback to `POST /api/v1/webhooks/{gateway}`, `WebhookService` verifies HMAC-SHA256 + timestamp freshness, deduplicates via `UNIQUE(gateway_code, gateway_event_id)`, and settles `PENDING_GATEWAY → SUCCEEDED` exactly once.

### Q2: Two simultaneous withdrawals arrive for a wallet whose balance only covers one. What happens?
Both threads execute `WalletService.withdraw()`, which immediately acquires `PESSIMISTIC_WRITE` row locks on `[SYSTEM_CLEARING_ID, walletId]` in deterministic ascending UUID order (`ORDER BY w.id ASC`). PostgreSQL serializes the two transactions on the wallet row:
- Thread 1 sees `balance_paise == 50000`, deducts `50000`, commits `balance_paise == 0`.
- Thread 2 unblocks, reads the fresh committed `balance_paise == 0`, fails `LedgerService`'s `newBalance < 0` check (plus SQL `CHECK (balance_paise >= 0)` defense-in-depth), throws `422 INSUFFICIENT_FUNDS`, rolls back, and releases its `IN_PROGRESS` idempotency key.
Verified directly by `ConcurrencyTransferIT.twoSimultaneousWithdrawalsCoveringOnlyOneAllowsExactlyOne()`.

### Q3: Why do we need an `Idempotency-Key` if every payment already has a `paymentId` / `transactionId`?
The server generates `paymentId` *after* receiving the request. If a client times out waiting for the HTTP response (e.g., mobile network drop on UPI checkout) and retries `POST /api/v1/payments`, the server has no way to tell whether this is a retry or a brand-new purchase—without a client-generated `Idempotency-Key`, it would generate a second `paymentId` and charge the customer twice. `IdempotencyService` keys on `UNIQUE (user_id, endpoint, idempotency_key)` and compares the canonical SHA-256 payload hash (`409` on mismatch, exact replay with `Idempotent-Replay: true` on match).

### Q4: What happens when Kafka is unavailable?
Payments **never fail** because Kafka is down. `OutboxService.enqueue()` writes domain events to PostgreSQL `outbox_events` in the same ACID transaction as the ledger commit. `OutboxPublisherJob` backs off exponentially on send failure (or stays paused during `ChaosControlService.isKafkaPublishPaused()`), leaving events durably `PENDING` with zero lost messages. When Kafka recovers, `FOR UPDATE SKIP LOCKED` claims and drains every buffered event, and `DomainEventConsumer` deduplicates any redelivery via `processed_events(event_id PRIMARY KEY)`. Verified by `OutboxKafkaRecoveryIT`.

### Q5: How does gateway failover avoid double-charging the customer?
1. `PaymentOrchestrationService` only fails over on **explicitly retryable infrastructure failures** (`RETRYABLE_FAILURE`: timeout / HTTP 502 / 503). Explicit business declines (`DECLINED`, e.g. `INSUFFICIENT_FUNDS`) terminate immediately with 1 attempt—zero failover.
2. Every request includes a deterministic upstream idempotency token (`ezpay-pay-{paymentId}`), persisted in `payment_attempts.gateway_idempotency_key` and cached by `AbstractMockGatewayAdapter.idempotencyCache` so duplicate attempts against the same gateway never double-charge.
3. Locally in EZ-PAY's ledger, escrow is reserved **once** in Phase 1 regardless of how many gateway attempts run in Phase 2, and `PaymentSettlementService` locks the `Payment` row (`FOR UPDATE`) and checks `PaymentStateMachine` before settling **once**.

### Q6: How is ledger balance guaranteed at all times?
Three independent layers:
1. **Single write gate:** Only `LedgerService.postJournal()` mutates `wallets.balance_paise`, always writing ≥ 2 legs where `SUM(DEBIT) == SUM(CREDIT)`.
2. **PostgreSQL triggers:** `fn_forbid_ledger_mutation()` makes `journal_entries` and `ledger_entries` append-only; `fn_verify_journal_balanced()` (`DEFERRABLE INITIALLY DEFERRED`) rejects unbalanced commits even if raw SQL bypassed Java; `chk_user_wallet_non_negative` rejects negative user balances.
3. **Continuous reconciliation:** `ReconciliationService.reconcile()` (`GET /api/v1/admin/reconciliation`) verifies `SUM(DEBIT) == SUM(CREDIT)`, `SUM(all wallets) == 0`, and `wallet.balance_paise == SUM(CREDIT) - SUM(DEBIT)` per wallet.
