export type Role = "USER" | "ADMIN";
export type WalletType = "USER" | "SYSTEM_CLEARING" | "SYSTEM_ESCROW" | "SYSTEM_SETTLEMENT" | "SYSTEM_FEE";
export type PaymentMethod = "UPI" | "CARD" | "NETBANKING";
export type PaymentStatus =
  | "INITIATED"
  | "PENDING_GATEWAY"
  | "SUCCEEDED"
  | "FAILED"
  | "PARTIALLY_REFUNDED"
  | "REFUNDED";
export type ChaosMode = "NORMAL" | "PENDING_ASYNC" | "TIMEOUT" | "SERVER_ERROR" | "DECLINED";
export type CircuitState = "CLOSED" | "OPEN" | "HALF_OPEN";

export interface UserProfile {
  id: string;
  email: string;
  fullName: string;
  phone: string | null;
  upiHandle: string | null;
  role: Role;
  active: boolean;
  createdAt: string;
}

export interface AuthResponse {
  accessToken: string;
  tokenType: string;
  expiresInSeconds: number;
  user: UserProfile;
}

export interface Wallet {
  id: string;
  ownerUserId: string | null;
  walletType: WalletType;
  currency: string;
  label: string;
  balancePaise: number;
  status: "ACTIVE" | "FROZEN";
  createdAt: string;
  updatedAt: string;
}

export interface WalletOperationResponse {
  walletId: string;
  journalEntryId: string;
  operationType: string;
  amountPaise: number;
  balanceAfterPaise: number;
  currency: string;
  note: string;
  occurredAt: string;
}

export interface Transfer {
  id: string;
  sourceWalletId: string;
  targetWalletId: string;
  initiatedByUserId: string;
  amountPaise: number;
  currency: string;
  status: "COMPLETED" | "FAILED";
  note: string | null;
  journalEntryId: string | null;
  createdAt: string;
}

export interface PaymentAttempt {
  id: string;
  attemptNumber: number;
  gatewayCode: string;
  status: "SUCCEEDED" | "PENDING" | "RETRYABLE_FAILURE" | "DECLINED";
  retryable: boolean;
  latencyMs: number;
  gatewayReference: string | null;
  errorCode: string | null;
  errorMessage: string | null;
  gatewayIdempotencyKey?: string | null;
  createdAt: string;
}

export interface CandidateScore {
  gatewayCode: string;
  score: number;
  priority: number;
  feeBps: number;
  successRatePct: number;
  avgLatencyMs: number;
  circuitState: string;
  eligible: boolean;
  note: string;
}

export interface RoutingDecision {
  selectedGateway: string | null;
  reason: string;
  failoverAttempted: boolean;
  candidatesConsidered: CandidateScore[];
}

export interface PaymentTraceSpan {
  id: string;
  stage: string;
  status: string;
  latencyMs: number;
  detail: string | null;
  error: string | null;
  occurredAt: string;
}

export interface PaymentTrace {
  paymentId: string;
  correlationId: string | null;
  requestId: string | null;
  status: string;
  kafkaMode: string;
  routingDecision: RoutingDecision | null;
  spans: PaymentTraceSpan[];
}

export interface SystemMode {
  environmentMode: string;
  kafkaMode: "ACTIVE" | "OUTBOX_STORED_ONLY" | string;
  simulatedGateways: boolean;
}

export interface Refund {
  id: string;
  paymentId: string;
  requestedByUserId: string;
  amountPaise: number;
  feeRefundPaise: number;
  settlementRefundPaise: number;
  reason: string | null;
  status: "COMPLETED" | "FAILED";
  journalEntryId: string | null;
  createdAt: string;
}

export interface Payment {
  id: string;
  merchantRef: string;
  merchantName: string;
  userId: string;
  sourceWalletId: string;
  amountPaise: number;
  capturedPaise: number;
  refundedPaise: number;
  feePaise: number;
  refundedFeePaise: number;
  currency: string;
  paymentMethod: PaymentMethod;
  upiVpa: string | null;
  status: PaymentStatus;
  selectedGateway: string | null;
  gatewayReference: string | null;
  failureCode: string | null;
  failureMessage: string | null;
  requestedChaosMode: string | null;
  reserveJournalId: string | null;
  settlementJournalId: string | null;
  correlationId?: string | null;
  requestId?: string | null;
  routingDecision?: RoutingDecision | null;
  createdAt: string;
  updatedAt: string;
  attempts: PaymentAttempt[];
  refunds: Refund[];
}

export interface LedgerEntry {
  id: string;
  journalEntryId: string;
  walletId: string;
  direction: "DEBIT" | "CREDIT";
  amountPaise: number;
  currency: string;
  balanceAfterPaise: number;
  createdAt: string;
}

export interface JournalEntry {
  id: string;
  referenceType: string;
  referenceId: string;
  currency: string;
  description: string;
  createdByUserId: string | null;
  createdAt: string;
  totalDebitsPaise: number;
  totalCreditsPaise: number;
  balanced: boolean;
  entries: LedgerEntry[];
}

export interface GatewayHealth {
  gatewayCode: string;
  displayName: string;
  priority: number;
  feeBps: number;
  supportedMethods: string;
  enabled: boolean;
  chaosMode: ChaosMode;
  simulatedLatencyMs: number;
  circuitState: CircuitState;
  consecutiveFailures: number;
  totalRequests: number;
  totalFailures: number;
  successRatePct?: number;
  avgLatencyMs?: number;
  updatedAt: string;
}

export interface AdminOverview {
  environmentMode?: string;
  kafkaMode?: string;
  kafkaPublishPaused?: boolean;
  kafkaPauseExpiresAt?: string | null;
  totalUsers: number;
  totalWallets: number;
  totalPayments: number;
  totalTransfers: number;
  outboxPending: number;
  outboxPublished: number;
  outboxFailed: number;
  deadLetterCount: number;
  ledgerHealthy: boolean;
  totalDebitsPaise: number;
  totalCreditsPaise: number;
  clearingBalancePaise: number;
  escrowBalancePaise: number;
  settlementBalancePaise: number;
  feeRevenuePaise: number;
  gateways: GatewayHealth[];
}

export interface WalletReconciliationItem {
  walletId: string;
  walletType: string;
  label: string;
  cachedBalancePaise: number;
  ledgerBalancePaise: number;
  driftPaise: number;
  matched: boolean;
}

export interface ReconciliationReport {
  checkedAt: string;
  healthy: boolean;
  totalDebitsPaise: number;
  totalCreditsPaise: number;
  globalLedgerImbalancePaise: number;
  sumAllWalletBalancesPaise: number;
  walletsChecked: number;
  mismatchedWallets: number;
  items: WalletReconciliationItem[];
}

export interface OutboxEvent {
  id: string;
  aggregateType: string;
  aggregateId: string;
  eventType: string;
  topic: string;
  partitionKey: string;
  correlationId?: string | null;
  status: "PENDING" | "PROCESSING" | "PUBLISHED" | "FAILED";
  retryCount: number;
  lastError: string | null;
  createdAt: string;
  publishedAt: string | null;
}

export interface DeadLetterRecord {
  id: string;
  originalTopic: string;
  dltTopic: string;
  eventKey: string | null;
  payload: string;
  errorMessage: string | null;
  failedAt: string;
}

export interface AuditLogItem {
  id: string;
  actorUserId: string | null;
  actorEmail: string | null;
  action: string;
  resourceType: string;
  resourceId: string | null;
  details: string | null;
  traceId: string | null;
  createdAt: string;
}

export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface ApiErrorPayload {
  timestamp?: string;
  status: number;
  errorCode: string;
  message: string;
  traceId?: string;
  fieldErrors?: Record<string, string>;
}
