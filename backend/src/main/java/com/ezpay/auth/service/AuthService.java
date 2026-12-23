package com.ezpay.auth.service;

import com.ezpay.admin.service.AuditService;
import com.ezpay.auth.dto.AuthResponse;
import com.ezpay.auth.dto.LoginRequest;
import com.ezpay.auth.dto.RegisterRequest;
import com.ezpay.auth.dto.UserProfileResponse;
import com.ezpay.auth.entity.Role;
import com.ezpay.auth.entity.User;
import com.ezpay.auth.repository.UserRepository;
import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.security.AuthPrincipal;
import com.ezpay.common.security.JwtService;
import com.ezpay.wallet.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final WalletService walletService;
    private final AuditService auditService;

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "An account with this email already exists");
        }
        String upiHandle = resolveUpiHandle(req.upiHandle(), email);
        if (userRepository.existsByUpiHandleIgnoreCase(upiHandle)) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "This UPI handle is already taken");
        }

        Instant now = Instant.now();
        User user = User.builder()
                .id(UUID.randomUUID())
                .email(email)
                .passwordHash(passwordEncoder.encode(req.password()))
                .fullName(req.fullName().trim())
                .phone(req.phone() != null && !req.phone().isBlank() ? req.phone().trim() : null)
                .upiHandle(upiHandle)
                .role(Role.USER)
                .active(true)
                .createdAt(now)
                .updatedAt(now)
                .build();
        userRepository.save(user);

        // Automatically provision primary INR wallet
        walletService.createDefaultWallet(user.getId(), "Primary INR Wallet");

        auditService.record(user.getId(), user.getEmail(), "USER_REGISTERED",
                "USER", user.getId().toString(), "Registered new account with UPI " + upiHandle);

        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getRole().name());
        return new AuthResponse(token, "Bearer", jwtService.getExpirationSeconds(), toProfile(user));
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS, "Invalid email or password"));
        if (!user.isActive() || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "Invalid email or password");
        }
        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getRole().name());
        return new AuthResponse(token, "Bearer", jwtService.getExpirationSeconds(), toProfile(user));
    }

    @Transactional(readOnly = true)
    public UserProfileResponse me(AuthPrincipal principal) {
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "User not found"));
        return toProfile(user);
    }

    private String resolveUpiHandle(String requested, String email) {
        if (requested != null && !requested.isBlank()) {
            return requested.trim().toLowerCase(Locale.ROOT);
        }
        String prefix = email.substring(0, email.indexOf('@'))
                .replaceAll("[^a-z0-9._-]", "");
        if (prefix.length() < 3) {
            prefix = prefix + "pay";
        }
        String base = prefix + "@ezpay";
        if (!userRepository.existsByUpiHandleIgnoreCase(base)) {
            return base;
        }
        return prefix + "." + UUID.randomUUID().toString().substring(0, 4) + "@ezpay";
    }

    public UserProfileResponse toProfile(User u) {
        return new UserProfileResponse(
                u.getId(), u.getEmail(), u.getFullName(), u.getPhone(),
                u.getUpiHandle(), u.getRole().name(), u.isActive(), u.getCreatedAt()
        );
    }
}
