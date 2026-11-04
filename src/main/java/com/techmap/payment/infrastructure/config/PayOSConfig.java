package com.techmap.payment.infrastructure.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import vn.payos.PayOS;

import java.util.Arrays;

@Configuration
@EnableConfigurationProperties(PayOSProperties.class)
public class PayOSConfig implements EnvironmentAware {
    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Bean(destroyMethod = "close")
    public PayOS payOS(PayOSProperties properties) {
        boolean testProfile = Arrays.asList(environment.getActiveProfiles()).contains("test");
        if (!testProfile && (isBlank(properties.clientId()) || isBlank(properties.apiKey())
                || isBlank(properties.checksumKey()))) {
            throw new IllegalStateException("PAYOS_CLIENT_ID, PAYOS_API_KEY and PAYOS_CHECKSUM_KEY must be configured");
        }
        return new PayOS(properties.clientId(), properties.apiKey(), properties.checksumKey());
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
