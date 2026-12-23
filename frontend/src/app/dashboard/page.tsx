"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { ArrowUpRight, CreditCard, RefreshCw, Wallet as WalletIcon } from "lucide-react";
import { AppShell } from "@/components/AppShell";
import { Money } from "@/components/Money";
import { StatusBadge } from "@/components/StatusBadge";
import { DateTimeText } from "@/components/DateTimeText";
import { apiRequest, ApiClientError } from "@/lib/api";
import type { GatewayHealth, PageResponse, Payment, Transfer, Wallet } from "@/lib/types";

export default function DashboardPage() {
  const [wallets, setWallets] = useState<Wallet[]>([]);
  const [payments, setPayments] = useState<Payment[]>([]);
  const [transfers, setTransfers] = useState<Transfer[]>([]);
  const [gateways, setGateways] = useState<GatewayHealth[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  async function load() {
    setLoading(true);
    setError(null);
    try {
      const [w, p, t, g] = await Promise.all([
        apiRequest<Wallet[]>("/api/v1/wallets"),
        apiRequest<PageResponse<Payment>>("/api/v1/payments?size=5"),
        apiRequest<PageResponse<Transfer>>("/api/v1/transfers?size=5"),
        apiRequest<GatewayHealth[]>("/api/v1/gateways/health"),
      ]);
      setWallets(w.data);
      setPayments(p.data.items);
      setTransfers(t.data.items);
      setGateways(g.data);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : "Failed to load dashboard");
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void load();
  }, []);

  const totalBalancePaise = wallets.reduce((sum, w) => sum + w.balancePaise, 0);

  return (
    <AppShell
      title="Dashboard"
      subtitle="PAYMENTS MADE SIMPLE. INFRASTRUCTURE MADE SMART."
    >
      <div className="space-y-6">
        {error && (
          <div className="rounded-lg bg-rose-50 border border-rose-200 p-3 text-sm text-rose-700">
            {error}
          </div>
        )}

        <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
          <div className="rounded-xl bg-slate-950 text-white p-5">
            <div className="text-xs uppercase tracking-wider text-emerald-400 font-medium">
              Total INR Balance
            </div>
            <div className="mt-2 text-3xl font-bold">
              <Money paise={totalBalancePaise} />
            </div>
            <div className="mt-3 flex items-center justify-between text-xs text-slate-400">
              <span>{wallets.length} active wallet(s)</span>
              <Link href="/wallets" className="text-emerald-400 hover:underline inline-flex items-center gap-1">
                Manage <ArrowUpRight className="w-3.5 h-3.5" />
              </Link>
            </div>
          </div>

          <div className="rounded-xl bg-white border border-slate-200 p-5 flex flex-col justify-between">
            <div>
              <div className="text-xs uppercase tracking-wider text-slate-500 font-medium">
                Quick Actions
              </div>
              <div className="mt-3 flex flex-wrap gap-2">
                <Link
                  href="/wallets"
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg bg-emerald-600 text-white text-xs font-medium hover:bg-emerald-700"
                >
                  <WalletIcon className="w-3.5 h-3.5" /> Deposit / Transfer
                </Link>
                <Link
                  href="/payments"
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg bg-slate-900 text-white text-xs font-medium hover:bg-slate-800"
                >
                  <CreditCard className="w-3.5 h-3.5" /> New Payment
                </Link>
              </div>
            </div>
            <button
              type="button"
              onClick={() => void load()}
              className="mt-3 inline-flex items-center gap-1 text-xs text-slate-500 hover:text-slate-800 self-start"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} /> Refresh data
            </button>
          </div>

          <div className="rounded-xl bg-white border border-slate-200 p-5">
            <div className="text-xs uppercase tracking-wider text-slate-500 font-medium mb-3">
              Gateway Rails Health
            </div>
            <div className="space-y-2.5">
              {gateways.map((g) => (
                <div key={g.gatewayCode} className="flex items-center justify-between text-xs">
                  <div>
                    <div className="font-mono font-medium text-slate-800">{g.gatewayCode}</div>
                    <div className="text-slate-500">
                      P{g.priority} · {(g.feeBps / 100).toFixed(2)}% fee · {g.chaosMode}
                    </div>
                  </div>
                  <StatusBadge value={g.enabled ? g.circuitState : "FROZEN"} />
                </div>
              ))}
              {!loading && gateways.length === 0 && (
                <div className="text-xs text-slate-400">No gateways configured.</div>
              )}
            </div>
          </div>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
          <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-100 flex items-center justify-between">
              <h2 className="font-semibold text-slate-900">Recent Payments</h2>
              <Link href="/payments" className="text-xs font-medium text-emerald-700 hover:underline">
                View all
              </Link>
            </div>
            <div className="divide-y divide-slate-100">
              {payments.map((p) => (
                <Link
                  key={p.id}
                  href={`/payments/${p.id}`}
                  className="px-5 py-3.5 flex items-center justify-between hover:bg-slate-50 transition"
                >
                  <div>
                    <div className="text-sm font-medium text-slate-900">{p.merchantName}</div>
                    <div className="text-xs text-slate-500">
                      {p.paymentMethod} · {p.selectedGateway || "Routing"} · <DateTimeText iso={p.createdAt} />
                    </div>
                  </div>
                  <div className="text-right space-y-1">
                    <div className="text-sm font-semibold">
                      <Money paise={p.amountPaise} />
                    </div>
                    <StatusBadge value={p.status} />
                  </div>
                </Link>
              ))}
              {!loading && payments.length === 0 && (
                <div className="px-5 py-8 text-center text-sm text-slate-400">
                  No payments yet. Initiate one from the Payments page.
                </div>
              )}
            </div>
          </div>

          <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-100 flex items-center justify-between">
              <h2 className="font-semibold text-slate-900">Recent P2P Transfers</h2>
              <Link href="/wallets" className="text-xs font-medium text-emerald-700 hover:underline">
                New transfer
              </Link>
            </div>
            <div className="divide-y divide-slate-100">
              {transfers.map((t) => (
                <div key={t.id} className="px-5 py-3.5 flex items-center justify-between">
                  <div>
                    <div className="text-sm font-medium text-slate-900">{t.note || "P2P Transfer"}</div>
                    <div className="text-xs text-slate-500">
                      <DateTimeText iso={t.createdAt} />
                    </div>
                  </div>
                  <div className="text-right space-y-1">
                    <div className="text-sm font-semibold">
                      <Money paise={t.amountPaise} />
                    </div>
                    <StatusBadge value={t.status} />
                  </div>
                </div>
              ))}
              {!loading && transfers.length === 0 && (
                <div className="px-5 py-8 text-center text-sm text-slate-400">
                  No P2P transfers yet. Send to <span className="font-mono">priya@ezpay</span> to try.
                </div>
              )}
            </div>
          </div>
        </div>
      </div>
    </AppShell>
  );
}
