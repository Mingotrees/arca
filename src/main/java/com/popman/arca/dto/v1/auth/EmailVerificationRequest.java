package com.popman.arca.dto.v1.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record EmailVerificationRequest(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token) {
    @Override
    public String toString() {
        return "EmailVerificationRequest[redacted]";
    }
}
