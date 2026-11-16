package com.techmap.payment.infrastructure.stripe;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Configuration;

/** Ghi trang thai kenh the luc khoi dong; khong bao gio in gia tri key/secret. */
@Slf4j
@Configuration
@EnableConfigurationProperties(StripeProperties.class)
public class StripeConfig implements ApplicationRunner {
    private final StripeProperties properties;

    public StripeConfig(StripeProperties properties) {
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        switch (properties.availability()) {
            case READY -> log.info("Stripe card channel is enabled (sandbox key).");
            case DISABLED -> log.info("Stripe card channel is disabled.");
            case MISSING_CONFIG -> log.error("Stripe card channel disabled: STRIPE_SECRET_KEY (test key) "
                    + "and STRIPE_WEBHOOK_SECRET must be configured.");
            case LIVE_KEY_REJECTED -> log.error("Stripe card channel disabled: live keys are rejected; "
                    + "only sandbox/test keys are allowed.");
        }
    }
}
