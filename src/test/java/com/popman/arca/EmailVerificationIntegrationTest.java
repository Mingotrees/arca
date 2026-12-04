package com.popman.arca;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.popman.arca.service.recovery.RecoveryEmailSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.password-recovery.enabled=true",
        "app.password-recovery.reset-link-base-url=https://client.example.test/reset-password",
        "app.password-recovery.from=arca@example.test",
        "app.password-recovery.rate-key-secret=dGVzdC1vbmx5LXJhdGUta2V5LXdpdGgtYXQtbGVhc3QtMzItYnl0ZXM=",
        "app.email-verification.enabled=true",
        "app.email-verification.verify-link-base-url=https://client.example.test/verify-email",
        "app.email-verification.from=arca@example.test",
        "app.email-verification.rate-key-secret=dGVzdC1vbmx5LXJhdGUta2V5LXdpdGgtYXQtbGVhc3QtMzItYnl0ZXM=",
        "app.auth.allowed-email-domains=usc.edu.ph"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(EmailVerificationIntegrationTest.TestMail.class)
class EmailVerificationIntegrationTest {
    private static final String PASSWORD = "ValidPassword1!";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired CapturingMail mail;
    @Autowired MutableClock clock;
    @Autowired @Qualifier("recoveryMailExecutor") ThreadPoolTaskExecutor mailExecutor;

    @BeforeEach
    void clean() {
        mail.clear();
        clock.reset();
        for (String table : new String[]{
                "audit_events", "email_verification_tokens", "password_reset_tokens", "password_recovery_rate_limits",
                "files", "votes", "vaults", "post_tags", "posts", "post_identities", "user_roles", "refresh_tokens",
                "department_subjects", "subject_aliases", "subjects", "departments", "school", "banned_emails", "users"}) {
            jdbc.update("DELETE FROM " + table);
        }
    }

    @AfterEach
    void awaitMailCompletion() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while ((mailExecutor.getActiveCount() > 0 || mailExecutor.getQueueSize() > 0) && System.nanoTime() < deadline) {
            java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        assertEquals(0, mailExecutor.getActiveCount());
        assertEquals(0, mailExecutor.getQueueSize());
    }

    @Test
    void rejectsNonUscEmailsOnRegistration() throws Exception {
        for (String email : new String[]{"student@gmail.com", "student@fakeusc.edu.ph", "student@usc.edu.ph.evil.com"}) {
            mvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "first_name", "Test", "last_name", "User",
                                    "email", email, "password", PASSWORD))))
                    .andExpect(status().isBadRequest());
        }
        assertEquals(0, count("users"));
        assertEquals(0, count("email_verification_tokens"));
        assertNull(mail.verifications.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test
    void fullRegistrationVerificationAndLoginFlow() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "first_name", "Miggy", "last_name", "Student",
                                "email", " 22101234@USC.EDU.PH ", "password", PASSWORD))))
                .andExpect(status().isCreated());

        Delivery delivery = mail.takeVerification();
        assertEquals("22101234@usc.edu.ph", delivery.email());
        String token = delivery.token();
        assertTrue(token.matches("[A-Za-z0-9_-]{43}"));

        // Wrong password still returns 401 (does not leak unverified status)
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "22101234@usc.edu.ph", "password", "WrongPass1!"))))
                .andExpect(status().isUnauthorized());

        // Correct password before verification returns 403 with EMAIL_NOT_VERIFIED
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "22101234@usc.edu.ph", "password", PASSWORD))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));

        // Re-registering same unverified email still returns 400 (email already exists)
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "first_name", "Miggy", "last_name", "Student",
                                "email", "22101234@usc.edu.ph", "password", PASSWORD))))
                .andExpect(status().isBadRequest());

        // Verify email
        mvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isOk());

        // Reusing the same token fails with 400
        mvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isBadRequest());

        // Login now succeeds
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "22101234@usc.edu.ph", "password", PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty());
    }

    @Test
    void resendSupersedesOldTokenAndRespectsRateLimits() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "first_name", "Ana", "last_name", "Cruz",
                                "email", "22105555@usc.edu.ph", "password", PASSWORD))))
                .andExpect(status().isCreated());
        Delivery first = mail.takeVerification();

        // Resend issues a new token and revokes the first
        mvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "22105555@usc.edu.ph"))))
                .andExpect(status().isAccepted());
        Delivery second = mail.takeVerification();
        assertNotEquals(first.token(), second.token());

        // Old token rejected, new token accepted
        mvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", first.token()))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", second.token()))))
                .andExpect(status().isOk());

        // Missing or already-verified email still returns 202 and sends no email
        mvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "22105555@usc.edu.ph"))))
                .andExpect(status().isAccepted());
        assertNull(mail.verifications.poll(200, TimeUnit.MILLISECONDS));

        // 3rd resend hits per-email limit on 4th attempt (429 + Retry-After)
        mvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "22105555@usc.edu.ph"))))
                .andExpect(status().isAccepted());
        mvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "22105555@usc.edu.ph"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    void passwordResetMarksUnverifiedAccountAsVerified() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "first_name", "Ben", "last_name", "Lee",
                                "email", "22109999@usc.edu.ph", "password", PASSWORD))))
                .andExpect(status().isCreated());
        Delivery verification = mail.takeVerification();

        // Request and complete password reset without verifying first
        mvc.perform(post("/api/v1/auth/password-recovery")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "22109999@usc.edu.ph"))))
                .andExpect(status().isAccepted());
        Delivery reset = mail.takeReset();

        String newPass = "NewPassword2!";
        mvc.perform(post("/api/v1/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", reset.token(), "new_password", newPass))))
                .andExpect(status().isOk());

        // Old verification token is now revoked, and login with new password succeeds
        mvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", verification.token()))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "22109999@usc.edu.ph", "password", newPass))))
                .andExpect(status().isOk());
    }

    private int count(String from) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Integer.class);
    }

    record Delivery(String email, URI link) {
        String token() {
            return link.getFragment().substring("token=".length());
        }
    }

    static class CapturingMail implements RecoveryEmailSender {
        final BlockingQueue<Delivery> verifications = new LinkedBlockingQueue<>();
        final BlockingQueue<Delivery> resets = new LinkedBlockingQueue<>();

        @Override
        public void sendResetLink(String email, URI resetLink) {
            resets.add(new Delivery(email, resetLink));
        }

        @Override
        public void sendVerificationLink(String from, String email, URI verificationLink, Duration ttl) {
            verifications.add(new Delivery(email, verificationLink));
        }

        Delivery takeVerification() throws InterruptedException {
            Delivery d = verifications.poll(5, TimeUnit.SECONDS);
            assertNotNull(d, "Expected verification email");
            return d;
        }

        Delivery takeReset() throws InterruptedException {
            Delivery d = resets.poll(5, TimeUnit.SECONDS);
            assertNotNull(d, "Expected reset email");
            return d;
        }

        void clear() {
            verifications.clear();
            resets.clear();
        }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> instant = new AtomicReference<>(Instant.parse("2026-12-04T00:00:00Z"));
        void reset() { instant.set(Instant.parse("2026-12-04T00:00:00Z")); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant.get(); }
    }

    @TestConfiguration
    static class TestMail {
        @Bean @Primary CapturingMail capturingMail() { return new CapturingMail(); }
        @Bean @Primary MutableClock mutableClock() { return new MutableClock(); }
    }
}
