package com.techmap.payment;

import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.Subscription;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionBillingChannelTest {

    private static SubscriptionDocument legacyDocument(PlanType type) {
        // Tai lieu cu truoc change nay khong co field billing_channel.
        return SubscriptionDocument.builder().id("s1").userId("u1").planType(type)
                .status(SubscriptionStatus.ACTIVE).currentPeriodStart(Instant.now())
                .currentPeriodEnd(Instant.now().plusSeconds(3600)).active(true).build();
    }

    @Test
    void legacyPaidDocumentIsTreatedAsPayos() {
        Subscription sub = SubscriptionMapper.toDomain(legacyDocument(PlanType.PRO));
        assertThat(sub.getBillingChannel()).isNull();
        assertThat(sub.effectiveBillingChannel()).isEqualTo(BillingChannel.PAYOS);
    }

    @Test
    void freeDocumentHasNoChannel() {
        Subscription sub = SubscriptionMapper.toDomain(legacyDocument(PlanType.FREE));
        assertThat(sub.effectiveBillingChannel()).isNull();
    }

    @Test
    void channelSurvivesMapperRoundTrip() {
        SubscriptionDocument doc = legacyDocument(PlanType.PRO);
        doc.setBillingChannel(BillingChannel.STRIPE);
        Subscription sub = SubscriptionMapper.toDomain(doc);
        assertThat(sub.effectiveBillingChannel()).isEqualTo(BillingChannel.STRIPE);
        assertThat(SubscriptionMapper.toDocument(sub).getBillingChannel()).isEqualTo(BillingChannel.STRIPE);
    }

    @Test
    void thirteenArgConstructorStillWorksForExistingCallers() {
        Instant now = Instant.now();
        Subscription sub = new Subscription("s", "u", null, null, PlanType.PREMIUM, SubscriptionStatus.ACTIVE,
                now, null, false, true, now, now, null);
        assertThat(sub.getBillingChannel()).isNull();
        assertThat(sub.effectiveBillingChannel()).isEqualTo(BillingChannel.PAYOS);
    }

    @Test
    void newErrorCodesAreDistinctAndMapped() {
        assertThat(ErrorCode.BILLING_CHANNEL_CONFLICT.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ErrorCode.NO_RECURRING_SUBSCRIPTION.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ErrorCode.BILLING_CHANNEL_CONFLICT.getCode()).isEqualTo(7017);
        assertThat(ErrorCode.NO_RECURRING_SUBSCRIPTION.getCode()).isEqualTo(7018);
        assertThat(ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE.getCode()).isEqualTo(7019);
    }
}
