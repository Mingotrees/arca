package com.popman.arca.service.verification;

import com.popman.arca.repository.EmailVerificationTokenRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Component
@ConditionalOnProperty(name = "app.email-verification.enabled", havingValue = "true")
public class EmailVerificationMaintenance implements Runnable {
    private final EmailVerificationTokenRepository tokens;
    private final Clock clock;

    public EmailVerificationMaintenance(EmailVerificationTokenRepository tokens, Clock clock) {
        this.tokens = tokens;
        this.clock = clock;
    }

    @Override
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
    public void run() {
        LocalDateTime cutoff = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).minusDays(30);
        for (int i = 0; i < 10; i++) {
            int deleted = tokens.purgeExpiredBefore(cutoff, 10000);
            if (deleted < 10000) break;
        }
    }
}
