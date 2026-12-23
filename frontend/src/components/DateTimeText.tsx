"use client";

import React, { useEffect, useState } from "react";

/** Client-only formatted UTC/IST timestamp to avoid SSR hydration mismatches. */
export function DateTimeText({ iso }: { iso: string | null | undefined }) {
  const [formatted, setFormatted] = useState<string>("—");

  useEffect(() => {
    if (!iso) {
      setFormatted("—");
      return;
    }
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) {
      setFormatted(iso);
      return;
    }
    setFormatted(
      new Intl.DateTimeFormat("en-IN", {
        day: "2-digit",
        month: "short",
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit",
        hour12: false,
      }).format(d)
    );
  }, [iso]);

  return <span className="tabular-nums text-slate-600">{formatted}</span>;
}
