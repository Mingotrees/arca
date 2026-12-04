package com.popman.arca.service.recovery;

import java.net.URI;
import java.time.Duration;

public interface RecoveryEmailSender {
    void sendResetLink(String email, URI resetLink);
    default void sendVerificationLink(String from, String email, URI verificationLink, Duration ttl) {
        sendResetLink(email, verificationLink);
    }
    default void validateConfiguration() {}
}
