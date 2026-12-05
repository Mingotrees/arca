package com.popman.arca.dto.v1.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Locale;

public record ResendVerificationRequest(
        @NotBlank @Email @Size(max = 254) @Pattern(regexp = PasswordRecoveryRequest.EMAIL_PATTERN) String email) {
    public ResendVerificationRequest {
        email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    @Override
    public String toString() {
        return "ResendVerificationRequest[redacted]";
    }
}
