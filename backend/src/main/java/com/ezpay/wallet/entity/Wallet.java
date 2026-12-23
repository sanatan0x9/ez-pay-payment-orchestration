package com.ezpay.wallet.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "wallets")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Wallet {

    public static final UUID SYSTEM_CLEARING_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    public static final UUID SYSTEM_ESCROW_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    public static final UUID SYSTEM_SETTLEMENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    public static final UUID SYSTEM_FEE_ID = UUID.fromString("00000000-0000-0000-0000-000000000004");

    @Id
    private UUID id;

    @Column(name = "owner_user_id")
    private UUID ownerUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "wallet_type", nullable = false, length = 30)
    private WalletType walletType;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "label", nullable = false, length = 120)
    private String label;

    @Column(name = "balance_paise", nullable = false)
    private long balancePaise;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WalletStatus status;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
