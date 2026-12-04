package com.popman.arca.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.env.Environment;
import java.net.URI;
import java.time.Duration;
import java.util.Base64;

@ConfigurationProperties("app.email-verification")
public record EmailVerificationProperties(
        @DefaultValue("false") boolean enabled,
        URI verifyLinkBaseUrl,
        String from,
        @DefaultValue("PT24H") Duration tokenTtl,
        @DefaultValue("3") int resendEmailLimit,
        @DefaultValue("10") int resendIpLimit,
        @DefaultValue("20") int verifyIpLimit,
        String rateKeySecret) {

    public EmailVerificationProperties {
        if (tokenTtl == null || tokenTtl.compareTo(Duration.ofMinutes(5)) < 0 || tokenTtl.compareTo(Duration.ofHours(72)) > 0
                || resendEmailLimit < 1 || resendIpLimit < 1 || verifyIpLimit < 1) {
            throw new IllegalArgumentException("Invalid email verification lifetime or rate limits");
        }
    }

    public void validate(Environment environment) {
        if (!enabled) return;
        if (!"none".equalsIgnoreCase(environment.getProperty("server.forward-headers-strategy", "none"))) {
            throw new IllegalArgumentException("Email verification requires forward-headers-strategy=none and its explicit trusted-proxy policy");
        }
        if (verifyLinkBaseUrl == null || verifyLinkBaseUrl.getHost() == null || verifyLinkBaseUrl.getUserInfo() != null
                || verifyLinkBaseUrl.getQuery() != null || verifyLinkBaseUrl.getFragment() != null
                || !("https".equals(verifyLinkBaseUrl.getScheme()) || "http".equals(verifyLinkBaseUrl.getScheme()))) {
            throw new IllegalArgumentException("Configure an explicit HTTP(S) email verification frontend URL without query or fragment");
        }
        if (!PasswordRecoveryProperties.development(environment) && !"https".equals(verifyLinkBaseUrl.getScheme())) {
            throw new IllegalArgumentException("Production email verification links require HTTPS");
        }
        rateKeyBytes();
        if (from == null || from.isBlank() || from.contains("\r") || from.contains("\n")) {
            throw new IllegalArgumentException("Configure an email verification sender");
        }
    }

    public byte[] rateKeyBytes() {
        try {
            byte[] bytes = Base64.getDecoder().decode(rateKeySecret == null ? "" : rateKeySecret);
            if (bytes.length < 32) throw new IllegalArgumentException();
            return bytes;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Email verification rate-key-secret must encode at least 32 secret bytes");
        }
    }

    @Override
    public String toString() {
        return "EmailVerificationProperties[enabled=" + enabled + ", secrets=redacted]";
    }
}
