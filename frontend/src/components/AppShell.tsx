"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import {
  Activity,
  BookOpen,
  CreditCard,
  ExternalLink,
  FileText,
  FlaskConical,
  LayoutDashboard,
  LogOut,
  Menu,
  ShieldCheck,
  Wallet,
  X,
} from "lucide-react";
import { useAuth } from "@/lib/auth";
import { apiRequest, SWAGGER_URL } from "@/lib/api";
import type { SystemMode } from "@/lib/types";

export function AppShell({
  title,
  subtitle,
  children,
  requireAdmin = false,
}: {
  title: string;
  subtitle?: string;
  children: React.ReactNode;
  requireAdmin?: boolean;
}) {
  const { user, loading, logout } = useAuth();
  const pathname = usePathname();
  const router = useRouter();
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [systemMode, setSystemMode] = useState<SystemMode | null>(null);

  useEffect(() => {
    if (!loading && !user) {
      router.replace("/login");
    }
  }, [loading, user, router]);

  useEffect(() => {
    setDrawerOpen(false);
  }, [pathname]);

  useEffect(() => {
    let active = true;
    void apiRequest<SystemMode>("/api/v1/gateways/system-mode", { skipAuthRedirect: true })
      .then((res) => {
        if (active) setSystemMode(res.data);
      })
      .catch(() => {
        // Leave null if unreachable
      });
    return () => {
      active = false;
    };
  }, []);

  if (loading || !user) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-slate-50">
        <div className="text-sm text-slate-500 flex items-center gap-2">
          <Activity className="w-4 h-4 animate-pulse text-emerald-600" />
          Loading EZ-PAY workspace…
        </div>
      </div>
    );
  }

  if (requireAdmin && user.role !== "ADMIN") {
    return (
      <div className="min-h-screen flex items-center justify-center bg-slate-50 p-6">
        <div className="max-w-md w-full rounded-xl bg-white border border-slate-200 p-6 text-center shadow-sm">
          <ShieldCheck className="w-10 h-10 text-rose-500 mx-auto mb-3" />
          <h1 className="text-lg font-semibold text-slate-900">Admin Access Required</h1>
          <p className="text-sm text-slate-600 mt-1">
            Your account ({user.email}) has role <span className="font-mono">{user.role}</span>.
          </p>
          <Link
            href="/dashboard"
            className="mt-4 inline-flex items-center px-4 py-2 rounded-lg bg-slate-900 text-white text-sm font-medium hover:bg-slate-800"
          >
            Back to Dashboard
          </Link>
        </div>
      </div>
    );
  }

  const navItems = [
    { href: "/dashboard", label: "Dashboard", icon: LayoutDashboard },
    { href: "/wallets", label: "Wallets & Transfers", icon: Wallet },
    { href: "/payments", label: "Payments", icon: CreditCard },
    { href: "/ledger", label: "Ledger", icon: BookOpen },
    ...(user.role === "ADMIN" ? [{ href: "/admin", label: "Admin Console", icon: ShieldCheck }] : []),
    { href: "/docs", label: "Architecture & Docs", icon: FileText },
  ];

  const isOutboxOnly = systemMode?.kafkaMode === "OUTBOX_STORED_ONLY";

  const sidebarContent = (
    <div className="flex flex-col h-full bg-slate-950 text-slate-200">
      <div className="p-5 border-b border-slate-800 flex items-center justify-between">
        <Link href="/dashboard" className="flex items-center gap-2.5">
          <div className="w-8 h-8 rounded-lg bg-emerald-500 flex items-center justify-center text-slate-950 font-black text-sm">
            EZ
          </div>
          <div>
            <div className="font-bold tracking-tight text-white leading-none">EZ-PAY</div>
            <div className="text-[10px] text-emerald-400 tracking-wider uppercase mt-0.5">
              Orchestration
            </div>
          </div>
        </Link>
        <button
          type="button"
          aria-label="Close navigation menu"
          onClick={() => setDrawerOpen(false)}
          className="md:hidden p-1.5 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800"
        >
          <X className="w-5 h-5" />
        </button>
      </div>

      <nav className="flex-1 p-3 space-y-1 overflow-y-auto">
        {navItems.map((item) => {
          const Icon = item.icon;
          const active = pathname === item.href || pathname.startsWith(`${item.href}/`);
          return (
            <Link
              key={item.href}
              href={item.href}
              className={`flex items-center gap-3 px-3 py-2.5 rounded-lg text-sm font-medium transition ${
                active
                  ? "bg-emerald-600/20 text-emerald-300 border border-emerald-500/30"
                  : "text-slate-400 hover:text-white hover:bg-slate-900"
              }`}
            >
              <Icon className="w-4 h-4 shrink-0" />
              {item.label}
            </Link>
          );
        })}
        <a
          href={SWAGGER_URL}
          target="_blank"
          rel="noopener noreferrer"
          className="flex items-center gap-3 px-3 py-2.5 rounded-lg text-sm font-medium text-slate-400 hover:text-white hover:bg-slate-900 transition"
        >
          <ExternalLink className="w-4 h-4 shrink-0" />
          Swagger API Docs
        </a>
      </nav>

      <div className="p-4 border-t border-slate-800 space-y-3">
        <div className="text-xs">
          <div className="font-medium text-white truncate">{user.fullName}</div>
          <div className="text-slate-400 truncate">{user.email}</div>
          <div className="mt-1 inline-flex items-center gap-1.5 px-2 py-0.5 rounded bg-slate-800 text-emerald-300 font-mono text-[10px]">
            {user.role} {user.upiHandle ? `· ${user.upiHandle}` : ""}
          </div>
        </div>
        <button
          type="button"
          onClick={() => {
            logout();
            router.push("/login");
          }}
          className="w-full flex items-center justify-center gap-2 px-3 py-2 rounded-lg text-xs font-medium bg-slate-900 text-slate-300 hover:bg-slate-800 hover:text-white border border-slate-800"
        >
          <LogOut className="w-3.5 h-3.5" />
          Sign Out
        </button>
      </div>
    </div>
  );

  return (
    <div className="min-h-screen flex bg-slate-50">
      {/* Desktop persistent sidebar */}
      <aside className="hidden md:flex md:w-64 md:flex-col md:shrink-0 md:sticky md:top-0 md:h-screen">
        {sidebarContent}
      </aside>

      {/* Mobile slide-over drawer */}
      {drawerOpen && (
        <div className="fixed inset-0 z-50 md:hidden flex">
          <div
            className="fixed inset-0 bg-slate-950/60 backdrop-blur-xs"
            onClick={() => setDrawerOpen(false)}
          />
          <aside className="relative z-10 w-72 max-w-[85vw] h-full shadow-2xl">
            {sidebarContent}
          </aside>
        </div>
      )}

      <div className="flex-1 min-w-0 flex flex-col">
        {/* Compact mobile top header */}
        <div className="md:hidden sticky top-0 z-30 bg-slate-950 text-white px-4 h-14 flex items-center justify-between border-b border-slate-800">
          <button
            type="button"
            aria-label="Open navigation menu"
            onClick={() => setDrawerOpen(true)}
            className="p-2 -ml-2 rounded-lg text-slate-200 hover:bg-slate-800"
          >
            <Menu className="w-5 h-5" />
          </button>
          <Link href="/dashboard" className="flex items-center gap-2">
            <div className="w-7 h-7 rounded-md bg-emerald-500 text-slate-950 font-black text-xs flex items-center justify-center">
              EZ
            </div>
            <span className="font-bold tracking-tight text-sm">EZ-PAY</span>
          </Link>
          <Link
            href="/docs"
            className="text-xs text-emerald-300 font-medium hover:underline"
          >
            Docs
          </Link>
        </div>

        {/* Honest simulated-demo banner */}
        <div className="bg-amber-50 border-b border-amber-200 px-4 md:px-6 py-2">
          <div className="max-w-6xl mx-auto flex flex-wrap items-center justify-between gap-2 text-xs text-amber-900">
            <span className="inline-flex items-center gap-1.5 font-medium">
              <FlaskConical className="w-3.5 h-3.5 shrink-0 text-amber-700" />
              Simulated Gateways — Demo Environment (Not Real Money)
            </span>
            {isOutboxOnly ? (
              <span className="inline-flex items-center px-2 py-0.5 rounded-full bg-amber-100 border border-amber-300 font-mono text-[10px] font-semibold">
                Outbox Stored (Serverless Demo Mode)
              </span>
            ) : systemMode ? (
              <span className="inline-flex items-center px-2 py-0.5 rounded-full bg-emerald-100 border border-emerald-300 text-emerald-800 font-mono text-[10px] font-semibold">
                Kafka Event Bus: ACTIVE
              </span>
            ) : null}
          </div>
        </div>

        <header className="bg-white border-b border-slate-200 px-4 md:px-6 py-4">
          <div className="max-w-6xl mx-auto flex flex-wrap items-center justify-between gap-2">
            <div>
              <h1 className="text-lg md:text-xl font-semibold text-slate-900">{title}</h1>
              {subtitle && <p className="text-xs md:text-sm text-slate-500 mt-0.5">{subtitle}</p>}
            </div>
            <div className="hidden sm:flex items-center gap-3 text-xs">
              <Link href="/docs" className="text-slate-600 hover:text-emerald-700 font-medium">
                Docs &amp; Benchmarks
              </Link>
              <a
                href={SWAGGER_URL}
                target="_blank"
                rel="noopener noreferrer"
                className="text-emerald-700 hover:underline font-medium inline-flex items-center gap-1"
              >
                Swagger <ExternalLink className="w-3 h-3" />
              </a>
            </div>
          </div>
        </header>

        <main className="flex-1 max-w-6xl w-full mx-auto px-4 md:px-6 py-6">{children}</main>
      </div>
    </div>
  );
}
