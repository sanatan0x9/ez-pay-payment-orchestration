"use client";

import React, { useEffect, useState } from "react";
import { AlertCircle, ArrowLeftRight, CheckCircle2, Plus, Send } from "lucide-react";
import { AppShell } from "@/components/AppShell";
import { Money } from "@/components/Money";
import { StatusBadge } from "@/components/StatusBadge";
import { DateTimeText } from "@/components/DateTimeText";
import { apiRequest, ApiClientError } from "@/lib/api";
import { generateIdempotencyKey, parseRupeesToPaise, shortId } from "@/lib/format";
import type { PageResponse, Transfer, Wallet, WalletOperationResponse } from "@/lib/types";

export default function WalletsPage() {
  const [wallets, setWallets] = useState<Wallet[]>([]);
  const [transfers, setTransfers] = useState<Transfer[]>([]);
  const [selectedWalletId, setSelectedWalletId] = useState<string>("");
  const [loading, setLoading] = useState(true);

  const [newLabel, setNewLabel] = useState("");
  const [fundAmount, setFundAmount] = useState("500.00");
  const [fundNote, setFundNote] = useState("UPI top-up");
  const [fundMode, setFundMode] = useState<"DEPOSIT" | "WITHDRAW">("DEPOSIT");
  const [fundKey, setFundKey] = useState<string>(() => generateIdempotencyKey("wal"));
  const [fundBusy, setFundBusy] = useState(false);

  const [targetUpi, setTargetUpi] = useState("priya@ezpay");
  const [txAmount, setTxAmount] = useState("250.00");
  const [txNote, setTxNote] = useState("Lunch split");
  const [txKey, setTxKey] = useState<string>(() => generateIdempotencyKey("txf"));
  const [txBusy, setTxBusy] = useState(false);

  const [lastKey, setLastKey] = useState<string | null>(null);
  const [banner, setBanner] = useState<{ type: "ok" | "err" | "replay"; text: string } | null>(null);

  async function load() {
    setLoading(true);
    try {
      const [w, t] = await Promise.all([
        apiRequest<Wallet[]>("/api/v1/wallets"),
        apiRequest<PageResponse<Transfer>>("/api/v1/transfers?size=15"),
      ]);
      setWallets(w.data);
      setTransfers(t.data.items);
      if (w.data.length > 0 && !selectedWalletId) {
        setSelectedWalletId(w.data[0].id);
      }
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Failed to load wallets",
      });
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void load();
  }, []);

  async function handleCreateWallet(e: React.FormEvent) {
    e.preventDefault();
    if (!newLabel.trim()) return;
    setBanner(null);
    try {
      const res = await apiRequest<Wallet>("/api/v1/wallets", {
        method: "POST",
        body: { label: newLabel.trim() },
      });
      setNewLabel("");
      setSelectedWalletId(res.data.id);
      setBanner({ type: "ok", text: `Created wallet "${res.data.label}".` });
      await load();
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Could not create wallet",
      });
    }
  }

  async function handleFundSubmit(e: React.FormEvent, overrideKey?: string) {
    e.preventDefault();
    if (!selectedWalletId) return;
    const paise = parseRupeesToPaise(fundAmount);
    if (!paise) {
      setBanner({ type: "err", text: "Enter a valid positive INR amount (up to 2 decimal places)." });
      return;
    }
    const key = overrideKey || fundKey;
    setFundBusy(true);
    setBanner(null);
    try {
      const endpoint =
        fundMode === "DEPOSIT"
          ? `/api/v1/wallets/${selectedWalletId}/deposit`
          : `/api/v1/wallets/${selectedWalletId}/withdraw`;
      const res = await apiRequest<WalletOperationResponse>(endpoint, {
        method: "POST",
        idempotencyKey: key,
        body: { amountPaise: paise, note: fundNote.trim() || undefined },
      });
      setLastKey(key);
      if (res.replayed) {
        setBanner({
          type: "replay",
          text: `Idempotent Replay detected (Idempotent-Replay: true) for key ${key}. Balance was NOT mutated twice.`,
        });
      } else {
        setBanner({
          type: "ok",
          text: `${fundMode === "DEPOSIT" ? "Deposited" : "Withdrew"} ₹${fundAmount} cleanly (journal ${shortId(res.data.journalEntryId)}).`,
        });
      }
      await load();
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? `${err.errorCode}: ${err.message}` : "Operation failed",
      });
    } finally {
      setFundBusy(false);
    }
  }

  async function handleTransferSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!selectedWalletId) return;
    const paise = parseRupeesToPaise(txAmount);
    if (!paise) {
      setBanner({ type: "err", text: "Enter a valid positive transfer amount." });
      return;
    }
    setTxBusy(true);
    setBanner(null);
    try {
      const trimmed = targetUpi.trim();
      const isUuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(trimmed);
      const body = isUuid
        ? { sourceWalletId: selectedWalletId, targetWalletId: trimmed, amountPaise: paise, note: txNote.trim() || undefined }
        : { sourceWalletId: selectedWalletId, targetUpiHandle: trimmed, amountPaise: paise, note: txNote.trim() || undefined };
      const res = await apiRequest<Transfer>("/api/v1/transfers", {
        method: "POST",
        idempotencyKey: txKey,
        body,
      });
      setBanner({
        type: res.replayed ? "replay" : "ok",
        text: res.replayed
          ? `Idempotent Replay (Idempotent-Replay: true) for transfer key ${txKey}.`
          : `Transfer completed (${shortId(res.data.id)}) · journal ${shortId(res.data.journalEntryId)}.`,
      });
      setTxKey(generateIdempotencyKey("txf"));
      await load();
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? `${err.errorCode}: ${err.message}` : "Transfer failed",
      });
    } finally {
      setTxBusy(false);
    }
  }

  return (
    <AppShell
      title="Wallets & P2P Transfers"
      subtitle="Double-entry INR/paise wallets with mandatory Idempotency-Key protection and deadlock-free transfers."
    >
      <div className="space-y-6">
        {banner && (
          <div
            role="status"
            className={`rounded-lg border p-3.5 text-sm flex items-start gap-2.5 ${
              banner.type === "err"
                ? "bg-rose-50 border-rose-200 text-rose-800"
                : banner.type === "replay"
                ? "bg-amber-50 border-amber-200 text-amber-900"
                : "bg-emerald-50 border-emerald-200 text-emerald-800"
            }`}
          >
            {banner.type === "err" ? (
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
            ) : (
              <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5" />
            )}
            <span>{banner.text}</span>
          </div>
        )}

        <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
          {wallets.map((w) => {
            const active = w.id === selectedWalletId;
            return (
              <button
                type="button"
                key={w.id}
                onClick={() => setSelectedWalletId(w.id)}
                className={`text-left rounded-xl border p-4 transition ${
                  active
                    ? "bg-slate-950 text-white border-slate-950 shadow-sm"
                    : "bg-white text-slate-900 border-slate-200 hover:border-emerald-400"
                }`}
              >
                <div className="flex items-center justify-between">
                  <span className="text-sm font-medium">{w.label}</span>
                  <StatusBadge value={w.status} />
                </div>
                <div className="mt-3 text-2xl font-bold">
                  <Money paise={w.balancePaise} />
                </div>
                <div className={`mt-2 text-[11px] font-mono ${active ? "text-slate-400" : "text-slate-500"}`}>
                  {shortId(w.id)}
                </div>
              </button>
            );
          })}

          <form
            onSubmit={handleCreateWallet}
            className="rounded-xl border border-dashed border-slate-300 bg-white p-4 flex flex-col justify-between gap-3"
          >
            <div className="text-sm font-medium text-slate-700">Create Additional INR Wallet</div>
            <input
              value={newLabel}
              onChange={(e) => setNewLabel(e.target.value)}
              placeholder="e.g. Savings Vault"
              className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
            <button
              type="submit"
              disabled={!newLabel.trim()}
              className="inline-flex items-center justify-center gap-1.5 rounded-lg bg-slate-900 text-white py-2 text-xs font-medium hover:bg-slate-800 disabled:opacity-50"
            >
              <Plus className="w-3.5 h-3.5" /> Add Wallet
            </button>
          </form>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
          <div className="rounded-xl bg-white border border-slate-200 p-5">
            <div className="flex items-center justify-between mb-4">
              <h2 className="font-semibold text-slate-900 flex items-center gap-2">
                <ArrowLeftRight className="w-4 h-4 text-emerald-600" /> Deposit / Withdraw
              </h2>
              <div className="inline-flex rounded-lg border border-slate-200 p-0.5 text-xs">
                <button
                  type="button"
                  onClick={() => {
                    setFundMode("DEPOSIT");
                    setFundKey(generateIdempotencyKey("dep"));
                  }}
                  className={`px-3 py-1 rounded-md font-medium ${
                    fundMode === "DEPOSIT" ? "bg-emerald-600 text-white" : "text-slate-600"
                  }`}
                >
                  Deposit
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setFundMode("WITHDRAW");
                    setFundKey(generateIdempotencyKey("wd"));
                  }}
                  className={`px-3 py-1 rounded-md font-medium ${
                    fundMode === "WITHDRAW" ? "bg-slate-900 text-white" : "text-slate-600"
                  }`}
                >
                  Withdraw
                </button>
              </div>
            </div>

            <div className="mb-3 rounded-lg bg-amber-50 border border-amber-200 px-3 py-1.5 text-[11px] text-amber-900">
              Simulated bank/UPI rail — demo funds only, not real money.
            </div>
            <form onSubmit={(e) => void handleFundSubmit(e)} className="space-y-3">
              <div>
                <label htmlFor="fundAmount" className="block text-xs font-medium text-slate-600 mb-1">
                  Amount (₹ INR)
                </label>
                <input
                  id="fundAmount"
                  value={fundAmount}
                  onChange={(e) => {
                    setFundAmount(e.target.value);
                    setFundKey(generateIdempotencyKey(fundMode === "DEPOSIT" ? "dep" : "wd"));
                  }}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums"
                />
              </div>
              <div>
                <label htmlFor="fundNote" className="block text-xs font-medium text-slate-600 mb-1">
                  Note
                </label>
                <input
                  id="fundNote"
                  value={fundNote}
                  onChange={(e) => {
                    setFundNote(e.target.value);
                    setFundKey(generateIdempotencyKey(fundMode === "DEPOSIT" ? "dep" : "wd"));
                  }}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div className="text-[11px] font-mono text-slate-500 bg-slate-50 border border-slate-200 rounded-lg px-3 py-2">
                Idempotency-Key: {fundKey}
              </div>
              <div className="flex flex-wrap gap-2">
                <button
                  type="submit"
                  disabled={fundBusy || !selectedWalletId}
                  className="flex-1 rounded-lg bg-emerald-600 text-white py-2.5 text-sm font-semibold hover:bg-emerald-700 disabled:opacity-60"
                >
                  {fundBusy
                    ? "Processing…"
                    : fundMode === "DEPOSIT"
                    ? "Deposit Funds"
                    : "Withdraw Funds"}
                </button>
                {lastKey && (
                  <button
                    type="button"
                    disabled={fundBusy}
                    onClick={(e) => void handleFundSubmit(e, lastKey)}
                    className="rounded-lg border border-amber-300 bg-amber-50 text-amber-900 px-3 py-2 text-xs font-medium hover:bg-amber-100"
                  >
                    Replay Last Key
                  </button>
                )}
              </div>
            </form>
          </div>

          <div className="rounded-xl bg-white border border-slate-200 p-5">
            <h2 className="font-semibold text-slate-900 flex items-center gap-2 mb-4">
              <Send className="w-4 h-4 text-emerald-600" /> P2P Transfer
            </h2>
            <form onSubmit={(e) => void handleTransferSubmit(e)} className="space-y-3">
              <div>
                <label htmlFor="targetUpi" className="block text-xs font-medium text-slate-600 mb-1">
                  Recipient UPI Handle or Wallet UUID
                </label>
                <input
                  id="targetUpi"
                  value={targetUpi}
                  onChange={(e) => {
                    setTargetUpi(e.target.value);
                    setTxKey(generateIdempotencyKey("txf"));
                  }}
                  placeholder="priya@ezpay"
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm font-mono"
                />
              </div>
              <div>
                <label htmlFor="txAmount" className="block text-xs font-medium text-slate-600 mb-1">
                  Amount (₹ INR)
                </label>
                <input
                  id="txAmount"
                  value={txAmount}
                  onChange={(e) => {
                    setTxAmount(e.target.value);
                    setTxKey(generateIdempotencyKey("txf"));
                  }}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums"
                />
              </div>
              <div>
                <label htmlFor="txNote" className="block text-xs font-medium text-slate-600 mb-1">
                  Transfer Note
                </label>
                <input
                  id="txNote"
                  value={txNote}
                  onChange={(e) => setTxNote(e.target.value)}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div className="text-[11px] font-mono text-slate-500 bg-slate-50 border border-slate-200 rounded-lg px-3 py-2">
                Idempotency-Key: {txKey}
              </div>
              <button
                type="submit"
                disabled={txBusy || !selectedWalletId}
                className="w-full rounded-lg bg-slate-950 text-white py-2.5 text-sm font-semibold hover:bg-slate-800 disabled:opacity-60"
              >
                {txBusy ? "Transferring…" : "Send Instant P2P Transfer"}
              </button>
            </form>
          </div>
        </div>

        <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
          <div className="px-5 py-4 border-b border-slate-100">
            <h2 className="font-semibold text-slate-900">Transfer History</h2>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs text-slate-500 uppercase tracking-wider">
                <tr>
                  <th className="px-5 py-3 text-left">Transfer ID</th>
                  <th className="px-5 py-3 text-left">Note</th>
                  <th className="px-5 py-3 text-left">Journal</th>
                  <th className="px-5 py-3 text-left">Status</th>
                  <th className="px-5 py-3 text-left">Time</th>
                  <th className="px-5 py-3 text-right">Amount</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {transfers.map((t) => (
                  <tr key={t.id} className="hover:bg-slate-50">
                    <td className="px-5 py-3 font-mono text-xs text-slate-700">{shortId(t.id)}</td>
                    <td className="px-5 py-3 text-slate-700">{t.note || "—"}</td>
                    <td className="px-5 py-3 font-mono text-xs text-slate-500">{shortId(t.journalEntryId)}</td>
                    <td className="px-5 py-3"><StatusBadge value={t.status} /></td>
                    <td className="px-5 py-3 text-xs"><DateTimeText iso={t.createdAt} /></td>
                    <td className="px-5 py-3 text-right font-semibold"><Money paise={t.amountPaise} /></td>
                  </tr>
                ))}
                {!loading && transfers.length === 0 && (
                  <tr>
                    <td colSpan={6} className="px-5 py-8 text-center text-slate-400">
                      No transfers recorded yet.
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
