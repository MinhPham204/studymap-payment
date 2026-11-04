package com.techmap.payment.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "payment.payos")
public record PayOSProperties(String clientId, String apiKey, String checksumKey,
                              String returnUrl, String cancelUrl) {
}
