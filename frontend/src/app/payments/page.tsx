"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { AlertCircle, ArrowRight, CheckCircle2, Zap } from "lucide-react";
import { AppShell } from "@/components/AppShell";
import { Money } from "@/components/Money";
import { StatusBadge } from "@/components/StatusBadge";
import { DateTimeText } from "@/components/DateTimeText";
import { apiRequest, ApiClientError } from "@/lib/api";
import { generateIdempotencyKey, parseRupeesToPaise, shortId } from "@/lib/format";
import type { ChaosMode, PageResponse, Payment, PaymentMethod, Wallet } from "@/lib/types";

export default function PaymentsPage() {
  const [wallets, setWallets] = useState<Wallet[]>([]);
  const [payments, setPayments] = useState<Payment[]>([]);
  const [loading, setLoading] = useState(true);

  const [sourceWalletId, setSourceWalletId] = useState("");
  const [merchantName, setMerchantName] = useState("BharatCloud SaaS");
  const [merchantRef, setMerchantRef] = useState("INV-2026-01");
  const [amountRupees, setAmountRupees] = useState("1000.00");
  const [paymentMethod, setPaymentMethod] = useState<PaymentMethod>("UPI");
  const [upiVpa, setUpiVpa] = useState("aarav@ezpay");
  const [chaosMode, setChaosMode] = useState<ChaosMode>("NORMAL");
  const [idemKey, setIdemKey] = useState<string>(() => generateIdempotencyKey("pay"));
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<{ type: "ok" | "err"; text: string; paymentId?: string } | null>(null);

  async function load() {
    setLoading(true);
    try {
      const [w, p] = await Promise.all([
        apiRequest<Wallet[]>("/api/v1/wallets"),
        apiRequest<PageResponse<Payment>>("/api/v1/payments?size=25"),
      ]);
      setWallets(w.data);
      setPayments(p.data.items);
      if (w.data.length > 0 && !sourceWalletId) {
        setSourceWalletId(w.data[0].id);
      }
    } catch (err) {
      setNotice({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Failed to load payments",
      });
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void load();
  }, []);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    const paise = parseRupeesToPaise(amountRupees);
    if (!paise) {
      setNotice({ type: "err", text: "Enter a valid positive INR amount." });
      return;
    }
    setBusy(true);
    setNotice(null);
    try {
      const headers: Record<string, string> = {};
      if (chaosMode !== "NORMAL") {
        headers["X-Chaos-Mode"] = chaosMode;
      }
      const res = await apiRequest<Payment>("/api/v1/payments", {
        method: "POST",
        idempotencyKey: idemKey,
        headers,
        body: {
          sourceWalletId,
          merchantName: merchantName.trim(),
          merchantRef: merchantRef.trim(),
          amountPaise: paise,
          paymentMethod,
          upiVpa: paymentMethod === "UPI" ? upiVpa.trim() || undefined : undefined,
        },
      });
      setNotice({
        type: "ok",
        text: `Payment ${shortId(res.data.id)} finished with status ${res.data.status} via ${res.data.selectedGateway || "—"} (${res.data.attempts.length} attempt${res.data.attempts.length === 1 ? "" : "s"}).`,
        paymentId: res.data.id,
      });
      setIdemKey(generateIdempotencyKey("pay"));
      await load();
    } catch (err) {
      setNotice({
        type: "err",
        text: err instanceof ApiClientError ? `${err.errorCode}: ${err.message}` : "Payment initiation failed",
      });
    } finally {
      setBusy(false);
    }
  }

  return (
    <AppShell
      title="Payment Orchestration"
      subtitle="Initiate UPI / Card / NetBanking payments with escrow reserve, smart failover, and chaos testing."
    >
      <div className="space-y-6">
        {notice && (
          <div
            role="status"
            className={`rounded-lg border p-3.5 text-sm flex items-center justify-between gap-3 ${
              notice.type === "err"
                ? "bg-rose-50 border-rose-200 text-rose-800"
                : "bg-emerald-50 border-emerald-200 text-emerald-800"
            }`}
          >
            <div className="flex items-center gap-2">
              {notice.type === "err" ? (
                <AlertCircle className="w-4 h-4 shrink-0" />
              ) : (
                <CheckCircle2 className="w-4 h-4 shrink-0" />
              )}
              <span>{notice.text}</span>
            </div>
            {notice.paymentId && (
              <Link
                href={`/payments/${notice.paymentId}`}
                className="inline-flex items-center gap-1 text-xs font-semibold underline shrink-0"
              >
                Inspect Trace <ArrowRight className="w-3.5 h-3.5" />
              </Link>
            )}
          </div>
        )}

        <div className="rounded-xl bg-white border border-slate-200 p-6">
          <div className="flex flex-wrap items-center justify-between gap-2 mb-4">
            <h2 className="font-semibold text-slate-900 flex items-center gap-2">
              <Zap className="w-4 h-4 text-emerald-600" /> Initiate Orchestrated Payment
            </h2>
            <span className="text-[11px] font-medium px-2.5 py-0.5 rounded-full bg-amber-50 border border-amber-200 text-amber-900">
              Simulated Gateways · Demo Only
            </span>
          </div>
          <form onSubmit={(e) => void handleSubmit(e)} className="grid grid-cols-1 md:grid-cols-3 gap-4">
            <div>
              <label htmlFor="sourceWallet" className="block text-xs font-medium text-slate-600 mb-1">
                Funding Wallet
              </label>
              <select
                id="sourceWallet"
                value={sourceWalletId}
                onChange={(e) => setSourceWalletId(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm bg-white"
              >
                {wallets.map((w) => (
                  <option key={w.id} value={w.id}>
                    {w.label}
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label htmlFor="merchantName" className="block text-xs font-medium text-slate-600 mb-1">
                Merchant Name
              </label>
              <input
                id="merchantName"
                required
                value={merchantName}
                onChange={(e) => setMerchantName(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label htmlFor="merchantRef" className="block text-xs font-medium text-slate-600 mb-1">
                Merchant Order Ref
              </label>
              <input
                id="merchantRef"
                required
                value={merchantRef}
                onChange={(e) => setMerchantRef(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm font-mono"
              />
            </div>
            <div>
              <label htmlFor="payAmount" className="block text-xs font-medium text-slate-600 mb-1">
                Amount (₹ INR)
              </label>
              <input
                id="payAmount"
                required
                value={amountRupees}
                onChange={(e) => setAmountRupees(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums"
              />
            </div>
            <div>
              <label htmlFor="paymentMethod" className="block text-xs font-medium text-slate-600 mb-1">
                Payment Method
              </label>
              <select
                id="paymentMethod"
                value={paymentMethod}
                onChange={(e) => setPaymentMethod(e.target.value as PaymentMethod)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm bg-white"
              >
                <option value="UPI">UPI (Alpha primary)</option>
                <option value="CARD">CARD (Beta primary)</option>
                <option value="NETBANKING">NETBANKING</option>
              </select>
            </div>
            <div>
              <label htmlFor="chaosMode" className="block text-xs font-medium text-slate-600 mb-1">
                Simulated Failure Mode (X-Chaos-Mode)
              </label>
              <select
                id="chaosMode"
                value={chaosMode}
                onChange={(e) => setChaosMode(e.target.value as ChaosMode)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm bg-white"
              >
                <option value="NORMAL">NORMAL (succeeds on primary)</option>
                <option value="TIMEOUT">TIMEOUT (auto-fails over to secondary)</option>
                <option value="SERVER_ERROR">SERVER_ERROR 5xx (auto-fails over)</option>
                <option value="DECLINED">DECLINED (non-retryable, no failover)</option>
                <option value="PENDING_ASYNC">PENDING_ASYNC (settle via webhook)</option>
              </select>
            </div>
            {paymentMethod === "UPI" && (
              <div>
                <label htmlFor="upiVpa" className="block text-xs font-medium text-slate-600 mb-1">
                  UPI VPA
                </label>
                <input
                  id="upiVpa"
                  value={upiVpa}
                  onChange={(e) => setUpiVpa(e.target.value)}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm font-mono"
                />
              </div>
            )}
            <div className={paymentMethod === "UPI" ? "md:col-span-2 flex items-end gap-3" : "md:col-span-3 flex items-end gap-3"}>
              <div className="flex-1 text-[11px] font-mono text-slate-500 bg-slate-50 border border-slate-200 rounded-lg px-3 py-2.5 truncate">
                Idempotency-Key: {idemKey}
              </div>
              <button
                type="submit"
                disabled={busy || !sourceWalletId}
                className="rounded-lg bg-emerald-600 text-white px-6 py-2.5 text-sm font-semibold hover:bg-emerald-700 disabled:opacity-60 shrink-0"
              >
                {busy ? "Orchestrating…" : "Initiate Payment"}
              </button>
            </div>
          </form>
        </div>

        <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
          <div className="px-5 py-4 border-b border-slate-100">
            <h2 className="font-semibold text-slate-900">Payment History</h2>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs text-slate-500 uppercase tracking-wider">
                <tr>
                  <th className="px-5 py-3 text-left">Merchant</th>
                  <th className="px-5 py-3 text-left">Method / Rail</th>
                  <th className="px-5 py-3 text-left">Attempts</th>
                  <th className="px-5 py-3 text-left">Status</th>
                  <th className="px-5 py-3 text-left">Time</th>
                  <th className="px-5 py-3 text-right">Amount</th>
                  <th className="px-5 py-3 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {payments.map((p) => (
                  <tr key={p.id} className="hover:bg-slate-50">
                    <td className="px-5 py-3">
                      <div className="font-medium text-slate-900">{p.merchantName}</div>
                      <div className="text-xs font-mono text-slate-500">{p.merchantRef}</div>
                    </td>
                    <td className="px-5 py-3">
                      <div className="text-slate-800">{p.paymentMethod}</div>
                      <div className="text-xs font-mono text-slate-500">{p.selectedGateway || "—"}</div>
                    </td>
                    <td className="px-5 py-3 text-slate-600 tabular-nums">{p.attempts.length}</td>
                    <td className="px-5 py-3"><StatusBadge value={p.status} /></td>
                    <td className="px-5 py-3 text-xs"><DateTimeText iso={p.createdAt} /></td>
                    <td className="px-5 py-3 text-right font-semibold">
                      <Money paise={p.amountPaise} />
                    </td>
                    <td className="px-5 py-3 text-right">
                      <Link
                        href={`/payments/${p.id}`}
                        className="text-xs font-semibold text-emerald-700 hover:underline"
                      >
                        Details
                      </Link>
                    </td>
                  </tr>
                ))}
                {!loading && payments.length === 0 && (
                  <tr>
                    <td colSpan={7} className="px-5 py-8 text-center text-slate-400">
                      No payments yet.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </AppShell>
  );
}
