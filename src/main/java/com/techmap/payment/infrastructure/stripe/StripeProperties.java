package com.techmap.payment.infrastructure.stripe;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cau hinh kenh thanh toan the (Stripe sandbox). Kenh chi san sang khi
 * {@link #availability()} tra {@link Availability#READY}.
 */
@ConfigurationProperties(prefix = "payment.stripe")
public record StripeProperties(boolean enabled, String secretKey, String webhookSecret,
                               String successUrl, String cancelUrl, String portalReturnUrl,
                               boolean attachTestClock) {

    public enum Availability {
        DISABLED, MISSING_CONFIG, LIVE_KEY_REJECTED, READY
    }

    public Availability availability() {
        if (!enabled) {
            return Availability.DISABLED;
        }
        if (isBlank(secretKey) || isBlank(webhookSecret)) {
            return Availability.MISSING_CONFIG;
        }
        String key = secretKey.trim();
        if (key.startsWith("sk_live_") || key.startsWith("rk_live_")) {
            return Availability.LIVE_KEY_REJECTED;
        }
        if (!key.startsWith("sk_test_") && !key.startsWith("rk_test_")) {
            return Availability.MISSING_CONFIG;
        }
        return Availability.READY;
    }

    public boolean isReady() {
        return availability() == Availability.READY;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
