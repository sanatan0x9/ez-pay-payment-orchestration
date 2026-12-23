# EZ-PAY — Payment & Financial Orchestration Platform

> **PAYMENTS MADE SIMPLE. INFRASTRUCTURE MADE SMART.**
>
> *Formerly PAYSA.* A realistic, Indian-market-focused (**INR / paise**, UPI-style async payment flows) miniature **payment orchestration and financial infrastructure platform** built as a clean modular monolith.

## Live Demo & API

- **Web Console:** https://ez-pay-frontend.vercel.app
- **Backend API:** https://ez-pay-backend.vercel.app
- **Swagger UI:** https://ez-pay-frontend.vercel.app/swagger-ui/index.html
- **OpenAPI 3.1 JSON:** https://ez-pay-frontend.vercel.app/v3/api-docs
- **Health Check:** https://ez-pay-frontend.vercel.app/actuator/health
- **Demo User (simulated funds only, not real money):** `aarav@ezpay.in` / `User@12345` *(peer UPI: `priya@ezpay`; admin access uses a private environment-managed password and is never displayed publicly)*

> **Note:** Payment gateways (`GATEWAY_UPI_ALPHA`, `GATEWAY_PAY_BETA`) and wallet top-ups are **simulated adapters** in a demo environment—no real money moves. The live Vercel deployment runs in **Serverless Demo Mode (`kafkaMode: OUTBOX_STORED_ONLY`)** because Hobby containers scale to zero; domain events still commit durably to Neon PostgreSQL `outbox_events`. Full Apache Kafka (KRaft) publishing, consumption, and DLT handling run locally and in CI via `docker-compose.yml`.

---

## Documentation
- [Architecture & Mermaid Diagrams](docs/ARCHITECTURE.md) — system topology, payment state machine + failover, double-entry ledger, transactional outbox
- [Engineering Decisions & Interview Defense Q&A](docs/ENGINEERING_DECISIONS.md) — trade-offs + 6 deep Q&As mapped to actual code & SQL triggers
- [Benchmark Report (Real Measured Results)](docs/BENCHMARK_REPORT.md) — reproducible via `scripts/benchmark/run-benchmark.mjs`
- [CI Pipeline](.github/workflows/ci.yml) — backend unit/IT/concurrency/recovery tests (PostgreSQL + Redis), frontend typecheck + build, Docker image builds

---

## Implemented & Verified vs. Simulated / Demo

| Layer | Implemented & Verified (Real Infra / Tests) | Simulated / Demo |
| --- | --- | --- |
| **Ledger & Money** | True double-entry `journal_entries` + `ledger_entries` in `BIGINT` paise; PostgreSQL append-only & `DEFERRABLE` balance triggers; `CHECK (balance_paise >= 0)`; forced mid-tx rollback test; live reconciliation | Virtual demo wallet funds (not real INR/bank accounts) |
| **Idempotency** | PostgreSQL `UNIQUE (user_id, endpoint, idempotency_key)` + canonical SHA-256 hash; exact replay (`Idempotent-Replay: true`); 20× simultaneous identical burst test (`1` executed, `19` prevented) | — |
| **Concurrency** | Upfront ascending-UUID `PESSIMISTIC_WRITE` row locks (`ORDER BY id ASC`); 100× simultaneous transfers across 5 wallets; 2× simultaneous overdraft withdrawals (`1` succeeds, `1` fails) | — |
| **Payment Orchestration** | State machine, escrow reserve/release, dynamic scoring router (`GatewayRouter`), circuit breakers, `X-Correlation-Id` / `X-Request-Id` trace spans (`/api/v1/payments/{id}/trace`), fee-unwinding refunds | `GATEWAY_UPI_ALPHA` & `GATEWAY_PAY_BETA` are stateful mock adapters (simulated latency, timeout, 5xx, decline, async webhook) |
| **Webhooks & Events** | Constant-time HMAC-SHA256 verification (`{X-Timestamp}.{rawBody}`), timestamp skew window, DB event dedup, transactional `outbox_events` (`FOR UPDATE SKIP LOCKED`), Kafka KRaft recovery & `processed_events` dedup + DLT | Vercel live mode uses `EZPAY_KAFKA_ENABLED=false` (`OUTBOX_STORED_ONLY` — durable PostgreSQL outbox without live broker) |
| **Security & Observability** | Spring Security lambda DSL, JJWT 0.12.x (HS256 ≥ 256-bit), RBAC + IDOR checks, Redis Lua atomic rate limiting, Swagger UI, Actuator health only | Publicly visible non-admin demo user; private env-managed admin password |

---

## Benchmark Highlights (Measured — `docs/BENCHMARK_REPORT.md`)

Executed with `node scripts/benchmark/run-benchmark.mjs` against the local Docker Compose stack (PostgreSQL 16 + Redis 7 + Apache Kafka 3.8 KRaft, Windows 11 x64, Intel i7-1255U / 12 logical CPUs, 15.72 GB RAM):

| Benchmark | Total | Succeeded | Failed | TPS | p50 | p95 | p99 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Concurrent P2P Transfers (`c=10`) | 100 | 100 | 0 | **21.41** | 160.1 ms | 2439 ms | 3449.8 ms |
| Orchestrated Payments (`c=5`, mock ~110ms rail) | 20 | 20 | 0 | **10.96** | 379.1 ms | 592.7 ms | 767.7 ms |

- **20× Simultaneous Identical `Idempotency-Key` Burst:** `1` executed, **`19` duplicates prevented**.
- **Kafka Outage / Pause Recovery:** `52` committed events buffered `PENDING` in PostgreSQL; drained to `0 PENDING` in **`2863 ms`** after resume.
- **Post-Benchmark Reconciliation:** `healthy: true`, `DR = CR = 9,154,050 paise`, `0` drift, `0` mismatched wallets.

---

## Quick Start (Local Full Stack with Kafka KRaft)

```bash
cp .env.example .env
docker compose up -d --build
```

| Service | Default Host Port | Notes |
| --- | --- | --- |
| Frontend (Next.js 15) | `http://localhost:3000` | Responsive drawer, simulated-demo banner, trace timeline, admin console |
| Backend (Spring Boot 3.4 / Java 21) | `http://localhost:8085` | Swagger: `/swagger-ui/index.html` · Health: `/actuator/health` |
| PostgreSQL 16 | `5434` | Flyway `V1`–`V3`, `ddl-auto: validate` |
| Redis 7 | `6381` | Atomic Lua rate limiter |
| Apache Kafka 3.8 (KRaft) | `9093` (host) / `29092` (internal) | Dual-listener KRaft broker + `ezpay.events.DLT` |

### Running Tests & Benchmarks

```bash
# Backend: 16 unit + real PostgreSQL integration/concurrency/recovery tests
cd backend && ./mvnw test

# Frontend: strict TypeScript + production build + Playwright E2E
cd frontend && npm run typecheck && npm run build && npx playwright test

# Live Benchmark Suite (writes docs/BENCHMARK_REPORT.md)
BASE_URL=http://localhost:8085 node scripts/benchmark/run-benchmark.mjs
```

---

## Resume-Ready Bullet Points (Strictly Verified)
- Engineered **EZ-PAY**, a Java 21 / Spring Boot 3.4 payment orchestration platform with an immutable PostgreSQL double-entry ledger (append-only & `DEFERRABLE` balance triggers, integer paise arithmetic) achieving **0 drift** across 100× concurrent transfers and live reconciliation audits.
- Built DB-backed SHA-256 idempotency (`UNIQUE (user_id, endpoint, idempotency_key)`), upfront ascending-UUID `PESSIMISTIC_WRITE` row locking, and smart circuit-broken gateway failover with upstream idempotency tokens — verified under 20× duplicate bursts (`1` executed, `19` prevented) and 2× simultaneous overdraft races (`1` succeeded, `1` rejected).
- Implemented transactional outbox publishing (`FOR UPDATE SKIP LOCKED`) over Apache Kafka KRaft with idempotent consumer deduplication (`processed_events`), DLT handling, HMAC-SHA256 webhook verification, and `X-Correlation-Id` step-span tracing; measured **52 buffered outage events draining in 2.86 s** with zero data loss.
