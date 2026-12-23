package com.ezpay.auth.web;

import com.ezpay.auth.dto.AuthResponse;
import com.ezpay.auth.dto.LoginRequest;
import com.ezpay.auth.dto.RegisterRequest;
import com.ezpay.auth.dto.UserProfileResponse;
import com.ezpay.auth.service.AuthService;
import com.ezpay.common.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Register, login, and profile endpoints")
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a new USER account and auto-provision an INR wallet")
    public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
        return authService.register(req);
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate and receive a signed JWT")
    public AuthResponse login(@Valid @RequestBody LoginRequest req) {
        return authService.login(req);
    }

    @GetMapping("/me")
    @Operation(summary = "Return the authenticated user's profile")
    public UserProfileResponse me() {
        return authService.me(SecurityUtils.requirePrincipal());
    }
}
