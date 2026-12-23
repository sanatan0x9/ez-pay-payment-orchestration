package com.ezpay.admin.service;

import com.ezpay.auth.entity.Role;
import com.ezpay.auth.entity.User;
import com.ezpay.auth.repository.UserRepository;
import com.ezpay.common.config.EzPayProperties;
import com.ezpay.common.util.MoneyFormat;
import com.ezpay.ledger.entity.EntryDirection;
import com.ezpay.ledger.entity.ReferenceType;
import com.ezpay.ledger.service.LedgerService;
import com.ezpay.ledger.service.LedgerService.PostingLine;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.repository.WalletRepository;
import com.ezpay.wallet.service.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "ezpay.seed", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DataSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final WalletService walletService;
    private final LedgerService ledgerService;
    private final PasswordEncoder passwordEncoder;
    private final EzPayProperties properties;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String adminPwd = properties.getSeed().getAdminPassword();
        if (adminPwd == null || adminPwd.isBlank()) {
            adminPwd = "Admin@12345";
        }
        String demoPwd = properties.getSeed().getDemoUserPassword();
        if (demoPwd == null || demoPwd.isBlank()) {
            demoPwd = "User@12345";
        }
        seedUser("admin@ezpay.in", adminPwd, "EZ-PAY Operations Admin", "+91-9800000001", "admin@ezpay",
                Role.ADMIN, 5_000_000L); // ₹50,000.00
        seedUser("aarav@ezpay.in", demoPwd, "Aarav Sharma", "+91-9876543210", "aarav@ezpay",
                Role.USER, 2_500_000L); // ₹25,000.00
        seedUser("priya@ezpay.in", demoPwd, "Priya Patel", "+91-9876543211", "priya@ezpay",
                Role.USER, 1_000_000L); // ₹10,000.00
    }

    private void seedUser(String email, String rawPassword, String fullName, String phone,
                          String upiHandle, Role role, long initialPaise) {
        if (userRepository.existsByEmailIgnoreCase(email)) {
            return;
        }
        Instant now = Instant.now();
        User user = User.builder()
                .id(UUID.randomUUID())
                .email(email)
                .passwordHash(passwordEncoder.encode(rawPassword))
                .fullName(fullName)
                .phone(phone)
                .upiHandle(upiHandle)
                .role(role)
                .active(true)
                .createdAt(now)
                .updatedAt(now)
                .build();
        userRepository.save(user);

        Wallet wallet = walletService.createDefaultWallet(user.getId(), "Primary INR Wallet");
        if (initialPaise > 0) {
            ledgerService.postJournal(
                    ReferenceType.SEED,
                    wallet.getId(),
                    "Initial demo funding " + MoneyFormat.formatInr(initialPaise) + " for " + email,
                    user.getId(),
                    List.of(
                            new PostingLine(Wallet.SYSTEM_CLEARING_ID, EntryDirection.DEBIT, initialPaise),
                            new PostingLine(wallet.getId(), EntryDirection.CREDIT, initialPaise)
                    )
            );
        }
        log.info("Seeded {} account {} (UPI: {}, initial balance: {})",
                role, email, upiHandle, MoneyFormat.formatInr(initialPaise));
    }
}
