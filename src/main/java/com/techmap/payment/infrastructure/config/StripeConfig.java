package com.techmap.payment.infrastructure.config;

import com.stripe.Stripe;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.Arrays;

@Configuration
public class StripeConfig {

    @Value("${stripe.secret-key:}")
    private String secretKey;

    private final Environment environment;

    public StripeConfig(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void init() {
        boolean isTest = Arrays.asList(environment.getActiveProfiles()).contains("test");
        if (!isTest && (secretKey == null || secretKey.isBlank())) {
            throw new IllegalStateException("STRIPE_SECRET_KEY must be set in non-test profiles");
        }
        Stripe.apiKey = secretKey;
    }
}
