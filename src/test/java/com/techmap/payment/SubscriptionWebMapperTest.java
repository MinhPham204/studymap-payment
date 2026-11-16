package com.techmap.payment;

import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.Subscription;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.presentation.subscription.dto.SubscriptionWebMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionWebMapperTest {
    private static Plan plan(PlanType type) {
        return new Plan(type.name(), type.name(), type, type.isPaid() ? 99000 : 0, PeriodUnit.MONTH, 1, 500, 20, 50,
                true, true);
    }

    @Test
    void paidPlansOfferPayosAndCardWhenCardChannelIsEnabled() {
        assertThat(SubscriptionWebMapper.toDto(plan(PlanType.PRO), true).paymentChannels())
                .containsExactly(BillingChannel.PAYOS, BillingChannel.STRIPE);
        assertThat(SubscriptionWebMapper.toDto(plan(PlanType.PREMIUM), true).paymentChannels())
                .containsExactly(BillingChannel.PAYOS, BillingChannel.STRIPE);
    }

    @Test
    void paidPlansOfferOnlyPayosWhenCardChannelIsDisabled() {
        assertThat(SubscriptionWebMapper.toDto(plan(PlanType.PRO), false).paymentChannels())
                .containsExactly(BillingChannel.PAYOS);
    }

    @Test
    void freePlanHasNoPaymentChannel() {
        assertThat(SubscriptionWebMapper.toDto(plan(PlanType.FREE), true).paymentChannels()).isEmpty();
        assertThat(SubscriptionWebMapper.toDto(plan(PlanType.FREE), false).paymentChannels()).isEmpty();
    }

    @Test
    void currentSubscriptionExposesTheBillingChannelAndKeepsExistingFields() {
        Instant now = Instant.now();
        Subscription card = new Subscription("s1", "u1", "cus_1", "sub_1", PlanType.PRO, SubscriptionStatus.PAST_DUE,
                now, now.plusSeconds(3600), true, true, now, now, null, BillingChannel.STRIPE);
        var dto = SubscriptionWebMapper.toDto(card);
        assertThat(dto.billingChannel()).isEqualTo(BillingChannel.STRIPE);
        assertThat(dto.status()).isEqualTo(SubscriptionStatus.PAST_DUE);
        assertThat(dto.cancelAtPeriodEnd()).isTrue();
        assertThat(dto.planType()).isEqualTo(PlanType.PRO);

        Subscription legacy = new Subscription("s2", "u1", null, null, PlanType.PRO, SubscriptionStatus.ACTIVE,
                now, now.plusSeconds(3600), false, true, now, now, null);
        assertThat(SubscriptionWebMapper.toDto(legacy).billingChannel()).isEqualTo(BillingChannel.PAYOS);

        Subscription free = new Subscription(null, "u1", null, null, PlanType.FREE, SubscriptionStatus.ACTIVE,
                now, null, false, true, now, now, null);
        assertThat(SubscriptionWebMapper.toDto(free).billingChannel()).isNull();
    }
}
