package com.popman.arca.config;

import com.popman.arca.service.recovery.RecoveryEmailSender;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
@EnableConfigurationProperties(EmailVerificationProperties.class)
public class EmailVerificationConfiguration {
    @Bean
    SmartInitializingSingleton emailVerificationReadiness(
            EmailVerificationProperties settings,
            Environment environment,
            ObjectProvider<RecoveryEmailSender> sender) {
        return () -> {
            settings.validate(environment);
            if (settings.enabled()) {
                sender.getObject().validateConfiguration();
            }
        };
    }
}
