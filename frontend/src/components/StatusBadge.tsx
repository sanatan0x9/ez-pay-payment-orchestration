"use client";

import React from "react";

const STYLES: Record<string, string> = {
  SUCCEEDED: "bg-emerald-50 text-emerald-700 border-emerald-200",
  COMPLETED: "bg-emerald-50 text-emerald-700 border-emerald-200",
  PUBLISHED: "bg-emerald-50 text-emerald-700 border-emerald-200",
  PROCESSED: "bg-emerald-50 text-emerald-700 border-emerald-200",
  CLOSED: "bg-emerald-50 text-emerald-700 border-emerald-200",
  ACTIVE: "bg-emerald-50 text-emerald-700 border-emerald-200",
  NORMAL: "bg-emerald-50 text-emerald-700 border-emerald-200",
  CREDIT: "bg-emerald-50 text-emerald-700 border-emerald-200",
  PENDING_GATEWAY: "bg-amber-50 text-amber-800 border-amber-200",
  PENDING: "bg-amber-50 text-amber-800 border-amber-200",
  PENDING_ASYNC: "bg-amber-50 text-amber-800 border-amber-200",
  HALF_OPEN: "bg-amber-50 text-amber-800 border-amber-200",
  PARTIALLY_REFUNDED: "bg-sky-50 text-sky-700 border-sky-200",
  REFUNDED: "bg-slate-100 text-slate-700 border-slate-300",
  INITIATED: "bg-slate-100 text-slate-700 border-slate-200",
  DUPLICATE: "bg-slate-100 text-slate-600 border-slate-200",
  DEBIT: "bg-rose-50 text-rose-700 border-rose-200",
  FAILED: "bg-rose-50 text-rose-700 border-rose-200",
  DECLINED: "bg-rose-50 text-rose-700 border-rose-200",
  RETRYABLE_FAILURE: "bg-orange-50 text-orange-700 border-orange-200",
  OPEN: "bg-rose-50 text-rose-700 border-rose-200",
  TIMEOUT: "bg-orange-50 text-orange-700 border-orange-200",
  SERVER_ERROR: "bg-rose-50 text-rose-700 border-rose-200",
  FROZEN: "bg-rose-50 text-rose-700 border-rose-200",
};

export function StatusBadge({ value }: { value: string }) {
  const cls = STYLES[value] || "bg-slate-100 text-slate-700 border-slate-200";
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-medium tracking-wide ${cls}`}
    >
      {value.replace(/_/g, " ")}
    </span>
  );
}
