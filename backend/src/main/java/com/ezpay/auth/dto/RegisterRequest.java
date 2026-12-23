package com.ezpay.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 120)
        String fullName,

        @NotBlank(message = "Email is required")
        @Email(message = "Enter a valid email address")
        String email,

        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        String password,

        @Pattern(regexp = "^[0-9+\\-\\s]{8,20}$", message = "Enter a valid phone number")
        String phone,

        @Pattern(regexp = "^[a-zA-Z0-9._-]{3,40}@[a-zA-Z0-9._-]{2,30}$", message = "UPI handle must look like name@ezpay")
        String upiHandle
) {
}
