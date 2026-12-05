package com.popman.arca.service.verification;

import com.popman.arca.config.EmailVerificationProperties;
import com.popman.arca.dto.v1.auth.PasswordRecoveryRequest;
import com.popman.arca.entity.User;
import com.popman.arca.repository.EmailVerificationTokenRepository;
import com.popman.arca.repository.UserRepository;
import com.popman.arca.service.BannedEmailService;
import com.popman.arca.service.audit.AuditAction;
import com.popman.arca.service.audit.AuditService;
import com.popman.arca.service.recovery.RecoveryMailDispatcher;
import com.popman.arca.service.recovery.RecoveryRateLimiter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

@Service
public class EmailVerificationService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final EmailVerificationProperties settings;
    private final UserRepository users;
    private final EmailVerificationTokenRepository tokens;
    private final BannedEmailService banned;
    private final RecoveryRateLimiter rates;
    private final RecoveryMailDispatcher mail;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final AuditService audit;

    public EmailVerificationService(
            EmailVerificationProperties settings,
            UserRepository users,
            EmailVerificationTokenRepository tokens,
            BannedEmailService banned,
            RecoveryRateLimiter rates,
            RecoveryMailDispatcher mail,
            Clock clock,
            PlatformTransactionManager manager,
            AuditService audit) {
        this.settings = settings;
        this.users = users;
        this.tokens = tokens;
        this.banned = banned;
        this.rates = rates;
        this.mail = mail;
        this.clock = clock;
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public boolean isEnabled() {
        return settings.enabled();
    }

    public LocalDateTime nowUtc() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /** Called within the user registration transaction after persisting a new unverified user. */
    public void issueForNewUser(User user) {
        if (!settings.enabled()) return;
        String raw = generateRawToken();
        String hash = hash(raw);
        LocalDateTime now = nowUtc();
        tokens.revokeUnused(user.getId(), now);
        tokens.create(user.getId(), hash, now, now.plus(settings.tokenTtl()));
        mail.afterCommitVerification(settings.from(), user.getEmail(), buildLink(raw), settings.tokenTtl());
    }

    public void resend(String suppliedEmail, String ip) {
        requireEnabled();
        String email = suppliedEmail == null ? "" : suppliedEmail.strip().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !email.matches(PasswordRecoveryRequest.EMAIL_PATTERN)) {
            throw new IllegalArgumentException("Email must use the existing ASCII account format");
        }
        rates.verificationResend(email, ip, settings.resendEmailLimit(), settings.resendIpLimit(), settings.rateKeyBytes());
        String raw = generateRawToken();
        String hash = hash(raw);
        transaction.executeWithoutResult(tx -> {
            boolean blocked = banned.isBannedV1(email);
            var user = users.findByEmailForUpdate(email).orElse(null);
            if (user == null || blocked || user.isEmailVerified()) return;
            LocalDateTime now = nowUtc();
            tokens.revokeUnused(user.getId(), now);
            tokens.create(user.getId(), hash, now, now.plus(settings.tokenTtl()));
            mail.afterCommitVerification(settings.from(), user.getEmail(), buildLink(raw), settings.tokenTtl());
        });
    }

    public void verify(String raw, String ip) {
        requireEnabled();
        rates.verificationConfirm(ip, settings.verifyIpLimit(), settings.rateKeyBytes());
        if (raw == null || !raw.matches("[A-Za-z0-9_-]{43}")) {
            throw invalidToken();
        }
        String hash = hash(raw);
        transaction.executeWithoutResult(tx -> {
            var candidate = tokens.find(hash, false).orElseThrow(EmailVerificationService::invalidToken);
            var user = users.findByIdForUpdate(candidate.userId()).orElseThrow(EmailVerificationService::invalidToken);
            var token = tokens.find(hash, true).orElseThrow(EmailVerificationService::invalidToken);
            LocalDateTime now = nowUtc();
            if (!token.usableAt(now) || banned.isBannedV1(user.getEmail())) {
                throw invalidToken();
            }
            if (!tokens.consume(hash, now)) {
                throw invalidToken();
            }
            if (!user.isEmailVerified()) {
                user.setEmailVerifiedAt(now);
                users.saveAndFlush(user);
            }
            tokens.revokeUnused(user.getId(), now);
            audit.success(AuditAction.EMAIL_VERIFIED, user.getId(), user.getId());
        });
    }

    private void requireEnabled() {
        if (!settings.enabled()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Email verification is not configured");
        }
    }

    private URI buildLink(String raw) {
        return URI.create(settings.verifyLinkBaseUrl().toASCIIString() + "#token=" + raw);
    }

    private static String generateRawToken() {
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Verification digest unavailable");
        }
    }

    private static ResponseStatusException invalidToken() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired verification token");
    }
}
