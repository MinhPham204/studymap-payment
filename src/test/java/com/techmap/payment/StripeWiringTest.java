package com.techmap.payment;

import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionPersistencePort;
import com.techmap.payment.application.subscription.service.SubscriptionChannelGuard;
import com.techmap.payment.infrastructure.stripe.StripeCatalogRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeConfig;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeProperties;
import com.techmap.payment.infrastructure.stripe.StripeSubscriptionBillingAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context Spring day du dang that bai o moi truong nay vi thieu RabbitMQ (baseline), nen kiem tra rieng
 * viec Spring nap duoc cau hinh/adapter Stripe tu cac khoa application.yml.
 */
class StripeWiringTest {

    private AnnotationConfigApplicationContext context(Map<String, Object> properties) {
        var ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", properties));
        ctx.registerBean(StripeCatalogRefRepository.class, () -> mock(StripeCatalogRefRepository.class));
        ctx.registerBean(StripeCustomerRefRepository.class, () -> mock(StripeCustomerRefRepository.class));
        ctx.registerBean(SubscriptionPersistencePort.class, () -> mock(SubscriptionPersistencePort.class));
        ctx.register(StripeConfig.class, StripeSubscriptionBillingAdapter.class, SubscriptionChannelGuard.class);
        ctx.refresh();
        return ctx;
    }

    @Test
    void propertiesBindFromTheApplicationYmlKeysAndChannelIsReadyWithASandboxKey() {
        try (var ctx = context(Map.of("payment.stripe.enabled", "true",
                "payment.stripe.secret-key", "sk_test_abc", "payment.stripe.webhook-secret", "whsec_x",
                "payment.stripe.success-url", "http://localhost:3000/billing/success",
                "payment.stripe.attach-test-clock", "true"))) {
            StripeProperties properties = ctx.getBean(StripeProperties.class);
            assertThat(properties.enabled()).isTrue();
            assertThat(properties.attachTestClock()).isTrue();
            assertThat(properties.successUrl()).isEqualTo("http://localhost:3000/billing/success");
            assertThat(ctx.getBean(SubscriptionBillingPort.class).isAvailable()).isTrue();
        }
    }

    @Test
    void channelIsOffByDefaultAndTheAdapterStillWires() {
        try (var ctx = context(Map.of())) {
            assertThat(ctx.getBean(StripeProperties.class).enabled()).isFalse();
            assertThat(ctx.getBean(SubscriptionBillingPort.class).isAvailable()).isFalse();
            assertThat(ctx.getBean(SubscriptionChannelGuard.class)).isNotNull();
        }
    }

    @Test
    void liveKeyKeepsTheChannelOffEvenWhenEnabled() {
        try (var ctx = context(Map.of("payment.stripe.enabled", "true",
                "payment.stripe.secret-key", "sk_live_abc", "payment.stripe.webhook-secret", "whsec_x"))) {
            assertThat(ctx.getBean(SubscriptionBillingPort.class).isAvailable()).isFalse();
        }
    }
}
