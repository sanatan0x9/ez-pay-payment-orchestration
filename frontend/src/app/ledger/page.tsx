"use client";

import React, { useEffect, useState } from "react";
import { BookOpen } from "lucide-react";
import { AppShell } from "@/components/AppShell";
import { Money } from "@/components/Money";
import { StatusBadge } from "@/components/StatusBadge";
import { DateTimeText } from "@/components/DateTimeText";
import { apiRequest, ApiClientError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { shortId } from "@/lib/format";
import type { JournalEntry, LedgerEntry, PageResponse, Wallet } from "@/lib/types";

export default function LedgerPage() {
  const { user } = useAuth();
  const [wallets, setWallets] = useState<Wallet[]>([]);
  const [selectedWalletId, setSelectedWalletId] = useState("");
  const [entries, setEntries] = useState<LedgerEntry[]>([]);
  const [journals, setJournals] = useState<JournalEntry[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    void (async () => {
      try {
        const w = await apiRequest<Wallet[]>("/api/v1/wallets");
        setWallets(w.data);
        if (w.data.length > 0) {
          setSelectedWalletId(w.data[0].id);
        }
        if (user?.role === "ADMIN") {
          const j = await apiRequest<PageResponse<JournalEntry>>("/api/v1/ledger/journals?size=25");
          setJournals(j.data.items);
        }
      } catch (err) {
        setError(err instanceof ApiClientError ? err.message : "Failed to load ledger");
      }
    })();
  }, [user]);

  useEffect(() => {
    if (!selectedWalletId) return;
    void (async () => {
      try {
        const e = await apiRequest<PageResponse<LedgerEntry>>(
          `/api/v1/ledger/wallets/${selectedWalletId}/entries?size=30`
        );
        setEntries(e.data.items);
      } catch (err) {
        setError(err instanceof ApiClientError ? err.message : "Failed to load wallet ledger");
      }
    })();
  }, [selectedWalletId]);

  return (
    <AppShell
      title="Immutable Double-Entry Ledger"
      subtitle="Append-only ledger entries enforced by PostgreSQL immutability & deferred balance triggers."
    >
      <div className="space-y-6">
        {error && (
          <div className="rounded-lg bg-rose-50 border border-rose-200 p-3 text-sm text-rose-700">
            {error}
          </div>
        )}

        <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
          <div className="px-5 py-4 border-b border-slate-100 flex flex-wrap items-center justify-between gap-3">
            <h2 className="font-semibold text-slate-900 flex items-center gap-2">
              <BookOpen className="w-4 h-4 text-emerald-600" /> Wallet Ledger Entries
            </h2>
            <select
              value={selectedWalletId}
              onChange={(e) => setSelectedWalletId(e.target.value)}
              className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm bg-white"
            >
              {wallets.map((w) => (
                <option key={w.id} value={w.id}>
                  {w.label}
                </option>
              ))}
            </select>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs text-slate-500 uppercase tracking-wider">
                <tr>
                  <th className="px-5 py-3 text-left">Direction</th>
                  <th className="px-5 py-3 text-left">Journal ID</th>
                  <th className="px-5 py-3 text-left">Timestamp</th>
                  <th className="px-5 py-3 text-right">Amount</th>
                  <th className="px-5 py-3 text-right">Balance After</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {entries.map((e) => (
                  <tr key={e.id}>
                    <td className="px-5 py-3"><StatusBadge value={e.direction} /></td>
                    <td className="px-5 py-3 font-mono text-xs text-slate-600">{shortId(e.journalEntryId)}</td>
                    <td className="px-5 py-3 text-xs"><DateTimeText iso={e.createdAt} /></td>
                    <td className="px-5 py-3 text-right"><Money paise={e.amountPaise} /></td>
                    <td className="px-5 py-3 text-right font-semibold"><Money paise={e.balanceAfterPaise} /></td>
                  </tr>
                ))}
                {entries.length === 0 && (
                  <tr>
                    <td colSpan={5} className="px-5 py-8 text-center text-slate-400">
                      No ledger entries for this wallet yet.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>

        {user?.role === "ADMIN" && (
          <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-100">
              <h2 className="font-semibold text-slate-900">Global Journal Entries (Admin)</h2>
            </div>
            <div className="divide-y divide-slate-100">
              {journals.map((j) => (
                <div key={j.id} className="p-5 space-y-2">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <span className="font-mono text-xs font-semibold text-slate-900">{j.referenceType}</span>
                      <span className="text-xs text-slate-600 ml-2">{j.description}</span>
                    </div>
                    <div className="text-xs flex items-center gap-3">
                      <span className="text-slate-500">
                        DR <Money paise={j.totalDebitsPaise} /> = CR <Money paise={j.totalCreditsPaise} />
                      </span>
                      <StatusBadge value={j.balanced ? "COMPLETED" : "FAILED"} />
                    </div>
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}
      </div>
    </AppShell>
  );
}
