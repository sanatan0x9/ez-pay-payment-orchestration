-- =====================================================================
-- EZ-PAY V2 Seed System Accounts (INR) & Mock Indian Payment Gateways
-- =====================================================================

INSERT INTO wallets (id, owner_user_id, wallet_type, currency, label, balance_paise, status, version, created_at, updated_at)
VALUES
    ('00000000-0000-0000-0000-000000000001', NULL, 'SYSTEM_CLEARING',   'INR', 'EZ-PAY External Bank/UPI Clearing (INR)', 0, 'ACTIVE', 0, NOW(), NOW()),
    ('00000000-0000-0000-0000-000000000002', NULL, 'SYSTEM_ESCROW',     'INR', 'EZ-PAY In-Flight Payment Escrow (INR)',   0, 'ACTIVE', 0, NOW(), NOW()),
    ('00000000-0000-0000-0000-000000000003', NULL, 'SYSTEM_SETTLEMENT', 'INR', 'EZ-PAY Merchant Settlement Pool (INR)',   0, 'ACTIVE', 0, NOW(), NOW()),
    ('00000000-0000-0000-0000-000000000004', NULL, 'SYSTEM_FEE',        'INR', 'EZ-PAY Platform & Gateway Fee Revenue',   0, 'ACTIVE', 0, NOW(), NOW())
ON CONFLICT (id) DO NOTHING;

INSERT INTO gateway_configs (gateway_code, display_name, priority, fee_bps, supported_methods, enabled, chaos_mode, simulated_latency_ms, updated_at)
VALUES
    ('GATEWAY_UPI_ALPHA', 'Alpha UPI & NetBanking Rail', 1, 150, 'UPI,NETBANKING,CARD', TRUE, 'NORMAL', 110, NOW()),
    ('GATEWAY_PAY_BETA',  'Beta Multi-Rail Switch',      2, 200, 'CARD,UPI,NETBANKING', TRUE, 'NORMAL', 140, NOW())
ON CONFLICT (gateway_code) DO NOTHING;
