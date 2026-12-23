package com.ezpay.integration;

import com.ezpay.auth.entity.Role;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityAndIdorIT extends EzPayIntegrationTestBase {

    @Test
    void enforcesAuthRbacAndPreventsIdor() throws Exception {
        TestAccount userA = createAccount(Role.USER);
        TestAccount userB = createAccount(Role.USER);
        TestAccount admin = createAccount(Role.ADMIN);

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/v1/wallets"))
                .andExpect(status().isUnauthorized());

        // IDOR: User B cannot read or deposit into User A's wallet -> 403
        mockMvc.perform(get("/api/v1/wallets/{id}", userA.wallet().getId())
                        .header("Authorization", userB.bearer()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/wallets/{id}/deposit", userA.wallet().getId())
                        .header("Authorization", userB.bearer())
                        .header("Idempotency-Key", "idor-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":1000}"))
                .andExpect(status().isForbidden());

        // RBAC: regular USER cannot access admin overview -> 403
        mockMvc.perform(get("/api/v1/admin/overview")
                        .header("Authorization", userA.bearer()))
                .andExpect(status().isForbidden());

        // ADMIN can access overview -> 200
        mockMvc.perform(get("/api/v1/admin/overview")
                        .header("Authorization", admin.bearer()))
                .andExpect(status().isOk());
    }
}
