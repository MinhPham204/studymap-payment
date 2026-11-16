package com.techmap.payment;

import com.techmap.payment.infrastructure.stripe.StripeProperties;
import com.techmap.payment.infrastructure.stripe.StripeProperties.Availability;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StripePropertiesTest {

    private static StripeProperties props(boolean enabled, String key, String secret) {
        return new StripeProperties(enabled, key, secret, "s", "c", "p", false);
    }

    @Test
    void disabledByDefaultEvenWithValidKeys() {
        assertThat(props(false, "sk_test_abc", "whsec_x").availability()).isEqualTo(Availability.DISABLED);
        assertThat(props(false, "sk_test_abc", "whsec_x").isReady()).isFalse();
    }

    @Test
    void missingWebhookSecretOrKeyDisablesChannel() {
        assertThat(props(true, "sk_test_abc", "").availability()).isEqualTo(Availability.MISSING_CONFIG);
        assertThat(props(true, null, "whsec_x").availability()).isEqualTo(Availability.MISSING_CONFIG);
        assertThat(props(true, "not-a-stripe-key", "whsec_x").availability()).isEqualTo(Availability.MISSING_CONFIG);
    }

    @Test
    void liveKeysAreRejected() {
        assertThat(props(true, "sk_live_abc", "whsec_x").availability()).isEqualTo(Availability.LIVE_KEY_REJECTED);
        assertThat(props(true, "rk_live_abc", "whsec_x").availability()).isEqualTo(Availability.LIVE_KEY_REJECTED);
        assertThat(props(true, "sk_live_abc", "whsec_x").isReady()).isFalse();
    }

    @Test
    void sandboxKeyWithSecretIsReady() {
        assertThat(props(true, "sk_test_abc", "whsec_x").availability()).isEqualTo(Availability.READY);
        assertThat(props(true, "rk_test_abc", "whsec_x").isReady()).isTrue();
    }
}
