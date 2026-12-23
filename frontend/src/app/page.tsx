import Link from "next/link";
import {
  ArrowRight,
  CheckCircle2,
  ExternalLink,
  FlaskConical,
  GitBranch,
  KeyRound,
  Layers,
  Lock,
  ShieldCheck,
  Webhook,
} from "lucide-react";

const PILLARS = [
  {
    icon: Layers,
    title: "True Double-Entry Ledger",
    desc: "Append-only journal entries in integer paise with PostgreSQL deferred balance triggers ensuring debits strictly equal credits.",
  },
  {
    icon: KeyRound,
    title: "DB-Backed Idempotency",
    desc: "Every money mutation enforces UNIQUE (user_id, endpoint, idempotency_key) with SHA-256 payload hashing and exact replay.",
  },
  {
    icon: Lock,
    title: "Deadlock-Free Transfers",
    desc: "Pessimistic row locks acquired strictly in ascending UUID order eliminate AB-BA deadlocks under 100× concurrent load.",
  },
  {
    icon: GitBranch,
    title: "Smart Gateway Failover",
    desc: "Dynamic scoring across GATEWAY_UPI_ALPHA and GATEWAY_PAY_BETA with circuit breakers, upstream idempotency tokens, and zero blind retries on declines.",
  },
  {
    icon: Webhook,
    title: "HMAC-Verified Webhooks",
    desc: "Constant-time SHA-256 verification over raw bodies, replay-window timestamp checks, and deduplicated event ingestion.",
  },
  {
    icon: ShieldCheck,
    title: "Transactional Outbox + Tracing",
    desc: "Outbox rows commit atomically with ledger writes; full X-Correlation-Id step spans record every lifecycle stage end-to-end.",
  },
];

export default function LandingPage() {
  return (
    <div className="min-h-screen bg-white text-slate-900">
      <div className="bg-amber-50 border-b border-amber-200 px-6 py-2 text-center text-xs text-amber-900 font-medium">
        <span className="inline-flex items-center gap-1.5">
          <FlaskConical className="w-3.5 h-3.5 text-amber-700" />
          Simulated Gateways — Demo Environment (Not Real Money)
        </span>
      </div>

      <header className="border-b border-slate-200 bg-white/90 backdrop-blur sticky top-0 z-10">
        <div className="max-w-6xl mx-auto px-4 md:px-6 h-16 flex items-center justify-between gap-2">
          <div className="flex items-center gap-2.5">
            <div className="w-8 h-8 rounded-lg bg-slate-950 text-emerald-400 font-black text-sm flex items-center justify-center">
              EZ
            </div>
            <span className="font-bold tracking-tight text-lg">EZ-PAY</span>
          </div>
          <div className="flex items-center gap-2 md:gap-4">
            <Link
              href="/docs"
              className="hidden sm:inline-flex px-3 py-2 text-sm font-medium text-slate-600 hover:text-slate-950"
            >
              Docs
            </Link>
            <a
              href="/swagger-ui/index.html"
              target="_blank"
              rel="noopener noreferrer"
              className="hidden sm:inline-flex items-center gap-1 px-3 py-2 text-sm font-medium text-slate-600 hover:text-slate-950"
            >
              Swagger <ExternalLink className="w-3.5 h-3.5" />
            </a>
            <Link
              href="/login"
              className="px-3 md:px-4 py-2 text-sm font-medium text-slate-700 hover:text-slate-950"
            >
              Sign In
            </Link>
            <Link
              href="/register"
              className="px-3 md:px-4 py-2 rounded-lg bg-emerald-600 text-white text-sm font-medium hover:bg-emerald-700 transition"
            >
              Get Started
            </Link>
          </div>
        </div>
      </header>

      <main>
        <section className="max-w-6xl mx-auto px-4 md:px-6 py-14 md:py-20">
          <div className="max-w-3xl">
            <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs font-medium tracking-wide mb-6">
              <CheckCircle2 className="w-3.5 h-3.5" />
              INR / PAISE · UPI-STYLE ASYNC ORCHESTRATION
            </div>
            <h1 className="text-3xl md:text-5xl font-bold tracking-tight text-slate-950 leading-tight">
              PAYMENTS MADE SIMPLE.{" "}
              <span className="text-emerald-600">INFRASTRUCTURE MADE SMART.</span>
            </h1>
            <p className="mt-5 text-base md:text-lg text-slate-600 leading-relaxed">
              EZ-PAY is a production-minded payment orchestration and financial infrastructure
              platform built with Spring Boot 3.4, Java 21, PostgreSQL double-entry accounting,
              Redis rate limiting, Apache Kafka (KRaft), and Next.js.
            </p>
            <div className="mt-8 flex flex-wrap gap-3">
              <Link
                href="/login"
                className="inline-flex items-center gap-2 px-5 py-3 rounded-lg bg-slate-950 text-white text-sm font-medium hover:bg-slate-800 transition"
              >
                Open Console
                <ArrowRight className="w-4 h-4" />
              </Link>
              <Link
                href="/docs"
                className="inline-flex items-center gap-2 px-5 py-3 rounded-lg border border-slate-300 text-slate-800 text-sm font-medium hover:bg-slate-50 transition"
              >
                Architecture &amp; Benchmarks
              </Link>
            </div>
          </div>

          <div className="mt-14 grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-5">
            {PILLARS.map((p) => {
              const Icon = p.icon;
              return (
                <div
                  key={p.title}
                  className="rounded-xl border border-slate-200 bg-slate-50/70 p-5 hover:bg-white hover:shadow-sm transition"
                >
                  <div className="w-9 h-9 rounded-lg bg-emerald-100 text-emerald-700 flex items-center justify-center mb-3">
                    <Icon className="w-4 h-4" />
                  </div>
                  <h2 className="font-semibold text-slate-900">{p.title}</h2>
                  <p className="mt-1.5 text-sm text-slate-600 leading-relaxed">{p.desc}</p>
                </div>
              );
            })}
          </div>

          <div className="mt-14 rounded-xl border border-slate-200 bg-slate-950 text-slate-200 p-6 flex flex-col md:flex-row md:items-center justify-between gap-4">
            <div>
              <h3 className="font-semibold text-white">Simulated Demo Sandbox Account</h3>
              <p className="text-sm text-slate-400 mt-1 font-mono">
                User: aarav@ezpay.in / User@12345 · Peer UPI: priya@ezpay (not real money)
              </p>
            </div>
            <Link
              href="/login"
              className="inline-flex items-center justify-center px-4 py-2 rounded-lg bg-emerald-500 text-slate-950 text-sm font-semibold hover:bg-emerald-400 shrink-0"
            >
              Launch Demo
            </Link>
          </div>
        </section>
      </main>
    </div>
  );
}
