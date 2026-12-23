import Link from "next/link";
import { ArrowLeft, BookOpen, ExternalLink, FileCode2, Gauge, ShieldCheck } from "lucide-react";

const DECISIONS = [
  {
    q: "Why PostgreSQL over MongoDB?",
    a: "Money demands multi-row ACID transactions, row-level SELECT ... FOR UPDATE locks, CHECK constraints (balance_paise >= 0), append-only triggers, and deferred journal-balance constraint triggers. PostgreSQL enforces invariants inside the storage engine itself.",
  },
  {
    q: "Why Redis (and NOT as source of truth)?",
    a: "Redis powers atomic fixed-window rate limiting (Lua INCR + EXPIRE) and low-latency caching. Balances and idempotency keys stay strictly in PostgreSQL so cache evictions or restarts can never lose money or allow duplicate charges.",
  },
  {
    q: "Why Kafka + Transactional Outbox?",
    a: "Calling kafkaTemplate.send() directly inside a DB transaction risks dual-write divergence. Writing outbox_events in the same PostgreSQL transaction guarantees atomicity; OutboxPublisherJob claims rows with FOR UPDATE SKIP LOCKED and drains safely even after broker outages.",
  },
  {
    q: "How are double-spending and deadlocks prevented?",
    a: "LedgerService acquires PESSIMISTIC_WRITE locks strictly in ascending UUID order before reading wallet state, eliminating AB-BA deadlocks and Hibernate L1 lock-upgrade races. Idempotency keys enforce UNIQUE(user_id, endpoint, idempotency_key) with SHA-256 request hashing.",
  },
  {
    q: "Vercel Serverless Mode (Honest Trade-Off)",
    a: "On Vercel Hobby Containers (scale-to-zero, 2 GB / 1 vCPU), EZ-PAY uses Neon Postgres + Upstash Redis (TLS) with EZPAY_KAFKA_ENABLED=false (OUTBOX_STORED_ONLY). Events persist durably in PostgreSQL outbox_events without fake broker connections; local/CI Docker Compose runs the full Apache Kafka KRaft pipeline.",
  },
];

export default function DocsPage() {
  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      <header className="bg-white border-b border-slate-200 px-4 md:px-6 py-4">
        <div className="max-w-5xl mx-auto flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-3">
            <Link href="/dashboard" className="inline-flex items-center gap-1.5 text-sm text-slate-600 hover:text-slate-900">
              <ArrowLeft className="w-4 h-4" /> Console
            </Link>
            <span className="text-slate-300">|</span>
            <h1 className="font-semibold text-slate-900">EZ-PAY Architecture &amp; Engineering Docs</h1>
          </div>
          <div className="flex gap-2 text-xs">
            <a
              href="/swagger-ui/index.html"
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1 rounded-lg bg-emerald-600 text-white px-3 py-1.5 font-medium hover:bg-emerald-700"
            >
              Swagger UI <ExternalLink className="w-3 h-3" />
            </a>
            <a
              href="/actuator/health"
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1 rounded-lg border border-slate-300 bg-white px-3 py-1.5 font-medium text-slate-700 hover:bg-slate-50"
            >
              Health JSON <ExternalLink className="w-3 h-3" />
            </a>
          </div>
        </div>
      </header>

      <main className="max-w-5xl mx-auto px-4 md:px-6 py-8 space-y-8">
        <section className="grid grid-cols-1 md:grid-cols-3 gap-4">
          <div className="rounded-xl bg-white border border-slate-200 p-5">
            <BookOpen className="w-5 h-5 text-emerald-600 mb-2" />
            <h2 className="font-semibold text-sm">Architecture Diagrams</h2>
            <p className="text-xs text-slate-600 mt-1">
              System topology, payment lifecycle + failover, double-entry ledger, and transactional outbox Mermaid diagrams live in{" "}
              <span className="font-mono">docs/ARCHITECTURE.md</span>.
            </p>
          </div>
          <div className="rounded-xl bg-white border border-slate-200 p-5">
            <FileCode2 className="w-5 h-5 text-emerald-600 mb-2" />
            <h2 className="font-semibold text-sm">Engineering Decisions</h2>
            <p className="text-xs text-slate-600 mt-1">
              Deep trade-offs and 6-question Interview Defense Q&amp;A citing exact classes and SQL triggers live in{" "}
              <span className="font-mono">docs/ENGINEERING_DECISIONS.md</span>.
            </p>
          </div>
          <div className="rounded-xl bg-white border border-slate-200 p-5">
            <Gauge className="w-5 h-5 text-emerald-600 mb-2" />
            <h2 className="font-semibold text-sm">Reproducible Benchmarks</h2>
            <p className="text-xs text-slate-600 mt-1">
              Real measured TPS, p50/p95/p99 latencies, concurrency safety, and outage recovery live in{" "}
              <span className="font-mono">docs/BENCHMARK_REPORT.md</span> and <span className="font-mono">scripts/benchmark/</span>.
            </p>
          </div>
        </section>

        <section className="rounded-xl bg-white border border-slate-200 overflow-hidden">
          <div className="px-5 py-4 border-b border-slate-100 flex items-center gap-2">
            <ShieldCheck className="w-4 h-4 text-emerald-600" />
            <h2 className="font-semibold text-slate-900">Key Design Decisions &amp; Trade-Offs</h2>
          </div>
          <div className="divide-y divide-slate-100">
            {DECISIONS.map((d) => (
              <div key={d.q} className="p-5">
                <h3 className="font-semibold text-sm text-slate-900">{d.q}</h3>
                <p className="text-sm text-slate-600 mt-1.5 leading-relaxed">{d.a}</p>
              </div>
            ))}
          </div>
        </section>
      </main>
    </div>
  );
}
