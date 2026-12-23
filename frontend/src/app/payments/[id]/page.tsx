"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import {
  Activity,
  AlertCircle,
  ArrowLeft,
  CheckCircle2,
  GitBranch,
  RotateCcw,
  Webhook,
} from "lucide-react";
import { AppShell } from "@/components/AppShell";
import { Money } from "@/components/Money";
import { StatusBadge } from "@/components/StatusBadge";
import { DateTimeText } from "@/components/DateTimeText";
import { apiRequest, ApiClientError } from "@/lib/api";
import { formatInrFromPaise, generateIdempotencyKey, parseRupeesToPaise, shortId } from "@/lib/format";
import type { JournalEntry, Payment, PaymentTrace } from "@/lib/types";

export default function PaymentDetailPage() {
  const params = useParams<{ id: string }>();
  const paymentId = params.id;

  const [payment, setPayment] = useState<Payment | null>(null);
  const [trace, setTrace] = useState<PaymentTrace | null>(null);
  const [journals, setJournals] = useState<JournalEntry[]>([]);
  const [loading, setLoading] = useState(true);
  const [refundRupees, setRefundRupees] = useState("");
  const [refundReason, setRefundReason] = useState("Customer cancellation");
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<{ type: "ok" | "err"; text: string } | null>(null);

  async function load() {
    setLoading(true);
    try {
      const [p, tr, j] = await Promise.all([
        apiRequest<Payment>(`/api/v1/payments/${paymentId}`),
        apiRequest<PaymentTrace>(`/api/v1/payments/${paymentId}/trace`),
        apiRequest<JournalEntry[]>(`/api/v1/ledger/references/${paymentId}/journals`),
      ]);
      setPayment(p.data);
      setTrace(tr.data);
      setJournals(j.data);
      const remaining = p.data.capturedPaise - p.data.refundedPaise;
      if (remaining > 0 && !refundRupees) {
        setRefundRupees((remaining / 100).toFixed(2));
      }
    } catch (err) {
      setMsg({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Could not load payment",
      });
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void load();
  }, [paymentId]);

  async function handleSimulateWebhook(eventType: "PAYMENT_SUCCEEDED" | "PAYMENT_FAILED") {
    setBusy(true);
    setMsg(null);
    try {
      const res = await apiRequest<{ status: string; message: string }>(
        "/api/v1/gateways/simulate-webhook",
        {
          method: "POST",
          body: { paymentId, eventType },
        }
      );
      setMsg({ type: "ok", text: `Webhook ${res.data.status}: ${res.data.message}` });
      await load();
    } catch (err) {
      setMsg({
        type: "err",
        text: err instanceof ApiClientError ? `${err.errorCode}: ${err.message}` : "Webhook failed",
      });
    } finally {
      setBusy(false);
    }
  }

  async function handleRefund(e: React.FormEvent) {
    e.preventDefault();
    const paise = parseRupeesToPaise(refundRupees);
    if (!paise) {
      setMsg({ type: "err", text: "Enter a valid positive refund amount." });
      return;
    }
    setBusy(true);
    setMsg(null);
    try {
      await apiRequest(`/api/v1/payments/${paymentId}/refunds`, {
        method: "POST",
        idempotencyKey: generateIdempotencyKey("ref"),
        body: { amountPaise: paise, reason: refundReason.trim() || undefined },
      });
      setMsg({ type: "ok", text: `Refunded ${formatInrFromPaise(paise)} cleanly with compensating ledger journal.` });
      setRefundRupees("");
      await load();
    } catch (err) {
      setMsg({
        type: "err",
        text: err instanceof ApiClientError ? `${err.errorCode}: ${err.message}` : "Refund failed",
      });
    } finally {
      setBusy(false);
    }
  }

  const remainingPaise = payment ? payment.capturedPaise - payment.refundedPaise : 0;
  const canRefund = payment && (payment.status === "SUCCEEDED" || payment.status === "PARTIALLY_REFUNDED");

  return (
    <AppShell
      title={payment ? `Payment · ${payment.merchantName}` : "Payment Detail"}
      subtitle={payment ? `${payment.merchantRef} · ${payment.id}` : "Loading payment trace…"}
    >
      <div className="space-y-6">
        <Link href="/payments" className="inline-flex items-center gap-1.5 text-sm text-slate-600 hover:text-slate-900">
          <ArrowLeft className="w-4 h-4" /> Back to Payments
        </Link>

        {msg && (
          <div
            role="status"
            className={`rounded-lg border p-3.5 text-sm flex items-center gap-2 ${
              msg.type === "err"
                ? "bg-rose-50 border-rose-200 text-rose-800"
                : "bg-emerald-50 border-emerald-200 text-emerald-800"
            }`}
          >
            {msg.type === "err" ? <AlertCircle className="w-4 h-4 shrink-0" /> : <CheckCircle2 className="w-4 h-4 shrink-0" />}
            <span>{msg.text}</span>
          </div>
        )}

        {payment && (
          <>
            <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
              <div className="rounded-xl bg-white border border-slate-200 p-4">
                <div className="text-xs text-slate-500">Status</div>
                <div className="mt-2"><StatusBadge value={payment.status} /></div>
              </div>
              <div className="rounded-xl bg-white border border-slate-200 p-4">
                <div className="text-xs text-slate-500">Amount</div>
                <div className="mt-1 text-xl font-bold"><Money paise={payment.amountPaise} /></div>
              </div>
              <div className="rounded-xl bg-white border border-slate-200 p-4">
                <div className="text-xs text-slate-500">Gateway Fee</div>
                <div className="mt-1 text-xl font-bold"><Money paise={payment.feePaise} /></div>
              </div>
              <div className="rounded-xl bg-white border border-slate-200 p-4">
                <div className="text-xs text-slate-500">Refunded</div>
                <div className="mt-1 text-xl font-bold"><Money paise={payment.refundedPaise} /></div>
              </div>
            </div>

            {trace && (
              <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
                <div className="px-5 py-4 border-b border-slate-100 flex flex-wrap items-center justify-between gap-2">
                  <h2 className="font-semibold text-slate-900 flex items-center gap-2">
                    <Activity className="w-4 h-4 text-emerald-600" /> Distributed Transaction Trace
                  </h2>
                  <div className="text-[11px] font-mono text-slate-500 flex flex-wrap gap-3">
                    <span>corr: {trace.correlationId || "—"}</span>
                    <span>req: {trace.requestId || "—"}</span>
                    <span>eventBus: {trace.kafkaMode}</span>
                  </div>
                </div>
                <div className="p-5">
                  <ol className="relative border-l border-slate-200 ml-2 space-y-4">
                    {trace.spans.map((span) => (
                      <li key={span.id} className="ml-5">
                        <span
                          className={`absolute -left-1.5 mt-1.5 h-3 w-3 rounded-full border-2 border-white ${
                            span.error
                              ? "bg-rose-500"
                              : span.status === "PENDING"
                              ? "bg-amber-500"
                              : "bg-emerald-500"
                          }`}
                        />
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <div className="flex flex-wrap items-center gap-2">
                            <span className="font-mono text-xs font-semibold text-slate-900">
                              {span.stage}
                            </span>
                            <StatusBadge value={span.status} />
                            <span className="text-[11px] tabular-nums text-slate-500">
                              {span.latencyMs} ms
                            </span>
                          </div>
                          <span className="text-[11px]"><DateTimeText iso={span.occurredAt} /></span>
                        </div>
                        {span.detail && <p className="text-xs text-slate-600 mt-1 break-all">{span.detail}</p>}
                        {span.error && <p className="text-xs text-rose-700 mt-0.5 font-mono">{span.error}</p>}
                      </li>
                    ))}
                    {trace.spans.length === 0 && (
                      <li className="ml-5 text-xs text-slate-400">
                        Legacy payment created before V3 span tracing.
                      </li>
                    )}
                  </ol>
                </div>
              </div>
            )}

            {trace?.routingDecision && (
              <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
                <div className="px-5 py-4 border-b border-slate-100 flex flex-wrap items-center justify-between gap-2">
                  <h2 className="font-semibold text-slate-900 flex items-center gap-2">
                    <GitBranch className="w-4 h-4 text-emerald-600" /> Smart Gateway Routing Decision
                  </h2>
                  {trace.routingDecision.failoverAttempted && (
                    <StatusBadge value="RETRYABLE_FAILURE" />
                  )}
                </div>
                <div className="p-5 space-y-3">
                  <p className="text-xs text-slate-700 font-mono bg-slate-50 border border-slate-200 rounded-lg px-3 py-2">
                    {trace.routingDecision.reason}
                  </p>
                  <div className="overflow-x-auto">
                    <table className="w-full text-xs">
                      <thead className="bg-slate-50 text-slate-500 uppercase tracking-wider">
                        <tr>
                          <th className="px-4 py-2 text-left">Gateway</th>
                          <th className="px-4 py-2 text-right">Score</th>
                          <th className="px-4 py-2 text-right">Success</th>
                          <th className="px-4 py-2 text-right">Latency</th>
                          <th className="px-4 py-2 text-right">Fee</th>
                          <th className="px-4 py-2 text-left">Breaker</th>
                          <th className="px-4 py-2 text-left">Decision</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100">
                        {trace.routingDecision.candidatesConsidered.map((c) => (
                          <tr key={c.gatewayCode}>
                            <td className="px-4 py-2 font-mono font-medium">{c.gatewayCode}</td>
                            <td className="px-4 py-2 text-right tabular-nums font-semibold">{c.score}</td>
                            <td className="px-4 py-2 text-right tabular-nums">{c.successRatePct.toFixed(1)}%</td>
                            <td className="px-4 py-2 text-right tabular-nums whitespace-nowrap">{c.avgLatencyMs} ms</td>
                            <td className="px-4 py-2 text-right tabular-nums whitespace-nowrap">{(c.feeBps / 100).toFixed(2)}%</td>
                            <td className="px-4 py-2"><StatusBadge value={c.circuitState} /></td>
                            <td className="px-4 py-2 font-mono text-slate-600">{c.note}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </div>
              </div>
            )}

            {payment.status === "PENDING_GATEWAY" && (
              <div className="rounded-xl bg-amber-50 border border-amber-200 p-5 flex flex-col md:flex-row md:items-center justify-between gap-4">
                <div>
                  <h3 className="font-semibold text-amber-950 flex items-center gap-2">
                    <Webhook className="w-4 h-4" /> Awaiting Async Gateway Webhook
                  </h3>
                  <p className="text-sm text-amber-800 mt-1">
                    Funds are held in <span className="font-mono">SYSTEM_ESCROW</span>. Trigger an HMAC-SHA256 signed simulated webhook from{" "}
                    <span className="font-mono">{payment.selectedGateway}</span> to resolve this payment.
                  </p>
                </div>
                <div className="flex flex-wrap gap-2 shrink-0">
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void handleSimulateWebhook("PAYMENT_SUCCEEDED")}
                    className="rounded-lg bg-emerald-600 text-white px-4 py-2 text-xs font-semibold hover:bg-emerald-700 disabled:opacity-60"
                  >
                    Simulate Success Webhook
                  </button>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void handleSimulateWebhook("PAYMENT_FAILED")}
                    className="rounded-lg bg-rose-600 text-white px-4 py-2 text-xs font-semibold hover:bg-rose-700 disabled:opacity-60"
                  >
                    Simulate Failure Webhook
                  </button>
                </div>
              </div>
            )}

            {canRefund && (
              <div className="rounded-xl bg-white border border-slate-200 p-5">
                <h2 className="font-semibold text-slate-900 flex items-center gap-2 mb-3">
                  <RotateCcw className="w-4 h-4 text-emerald-600" /> Issue Partial or Full Refund
                </h2>
                <p className="text-xs text-slate-500 mb-3">
                  Remaining refundable balance: <Money paise={remainingPaise} />
                </p>
                <form onSubmit={(e) => void handleRefund(e)} className="flex flex-wrap items-end gap-3">
                  <div>
                    <label htmlFor="refundAmt" className="block text-xs font-medium text-slate-600 mb-1">
                      Refund Amount (₹ INR)
                    </label>
                    <input
                      id="refundAmt"
                      required
                      value={refundRupees}
                      onChange={(e) => setRefundRupees(e.target.value)}
                      className="rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums w-40"
                    />
                  </div>
                  <div className="flex-1 min-w-[200px]">
                    <label htmlFor="refundReason" className="block text-xs font-medium text-slate-600 mb-1">
                      Reason
                    </label>
                    <input
                      id="refundReason"
                      value={refundReason}
                      onChange={(e) => setRefundReason(e.target.value)}
                      className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                    />
                  </div>
                  <button
                    type="submit"
                    disabled={busy}
                    className="rounded-lg bg-slate-950 text-white px-5 py-2 text-sm font-semibold hover:bg-slate-800 disabled:opacity-60"
                  >
                    Issue Refund
                  </button>
                </form>
              </div>
            )}

            <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
              <div className="px-5 py-4 border-b border-slate-100">
                <h2 className="font-semibold text-slate-900">Gateway Routing Attempts ({payment.attempts.length})</h2>
              </div>
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead className="bg-slate-50 text-xs text-slate-500 uppercase tracking-wider">
                    <tr>
                      <th className="px-5 py-3 text-left">#</th>
                      <th className="px-5 py-3 text-left">Gateway</th>
                      <th className="px-5 py-3 text-left">Status</th>
                      <th className="px-5 py-3 text-left">Latency</th>
                      <th className="px-5 py-3 text-left">Ref / Error / Idem Token</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {payment.attempts.map((a) => (
                      <tr key={a.id}>
                        <td className="px-5 py-3 font-mono">{a.attemptNumber}</td>
                        <td className="px-5 py-3 font-mono text-xs whitespace-nowrap">{a.gatewayCode}</td>
                        <td className="px-5 py-3 whitespace-nowrap"><StatusBadge value={a.status} /></td>
                        <td className="px-5 py-3 tabular-nums text-xs whitespace-nowrap">{a.latencyMs} ms</td>
                        <td className="px-5 py-3 text-xs text-slate-600">
                          <div>{a.gatewayReference || `${a.errorCode || ""}: ${a.errorMessage || ""}`}</div>
                          {a.gatewayIdempotencyKey && (
                            <div className="font-mono text-[10px] text-slate-400">
                              idem: {a.gatewayIdempotencyKey}
                            </div>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>

            <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
              <div className="px-5 py-4 border-b border-slate-100">
                <h2 className="font-semibold text-slate-900">Double-Entry Ledger Journals ({journals.length})</h2>
              </div>
              <div className="divide-y divide-slate-100">
                {journals.map((j) => (
                  <div key={j.id} className="p-5 space-y-2">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <span className="font-mono text-xs font-semibold text-slate-800">{j.referenceType}</span>
                        <span className="text-xs text-slate-500 ml-2">{j.description}</span>
                      </div>
                      <div className="text-xs flex items-center gap-2">
                        <DateTimeText iso={j.createdAt} />
                        <StatusBadge value={j.balanced ? "COMPLETED" : "FAILED"} />
                      </div>
                    </div>
                    <div className="grid grid-cols-1 md:grid-cols-2 gap-2">
                      {j.entries.map((e) => (
                        <div
                          key={e.id}
                          className="rounded-lg bg-slate-50 border border-slate-200 px-3 py-2 flex items-center justify-between text-xs gap-2"
                        >
                          <div className="flex items-center gap-2">
                            <StatusBadge value={e.direction} />
                            <span className="font-mono text-slate-600">{shortId(e.walletId)}</span>
                          </div>
                          <Money paise={e.amountPaise} />
                        </div>
                      ))}
                    </div>
                  </div>
                ))}
                {!loading && journals.length === 0 && (
                  <div className="px-5 py-6 text-sm text-slate-400">No ledger journals found.</div>
                )}
              </div>
            </div>
          </>
        )}
      </div>
    </AppShell>
  );
}
