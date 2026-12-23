package com.ezpay.auth.dto;

import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        String email,
        String fullName,
        String phone,
        String upiHandle,
        String role,
        boolean active,
        Instant createdAt
) {
}
