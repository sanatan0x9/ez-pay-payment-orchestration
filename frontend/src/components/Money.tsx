"use client";

import React from "react";
import { formatInrFromPaise } from "@/lib/format";

export function Money({
  paise,
  className = "",
  colored = false,
}: {
  paise: number;
  className?: string;
  colored?: boolean;
}) {
  const colorClass = colored
    ? paise < 0
      ? "text-rose-600"
      : paise > 0
      ? "text-emerald-700"
      : "text-slate-700"
    : "";
  return (
    <span className={`whitespace-nowrap tabular-nums font-medium ${colorClass} ${className}`}>
      {formatInrFromPaise(paise)}
    </span>
  );
}
