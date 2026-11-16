package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.out.SubscriptionPersistencePort;
import com.techmap.payment.application.subscription.service.SubscriptionChannelGuard;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.Subscription;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SubscriptionChannelGuardTest {
    @Mock SubscriptionPersistencePort subscriptions;
    private SubscriptionChannelGuard guard;
    private static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");

    @BeforeEach
    void setUp() {
        guard = new SubscriptionChannelGuard(subscriptions);
    }

    private void current(PlanType plan, BillingChannel channel, SubscriptionStatus status,
                         Instant periodEnd, boolean cancelAtPeriodEnd) {
        when(subscriptions.findActiveByUserId("user-1")).thenReturn(Optional.of(new Subscription("s1", "user-1",
                null, null, plan, status, NOW.minusSeconds(86400), periodEnd, cancelAtPeriodEnd, true,
                NOW, NOW, null, channel)));
    }

    private static void assertCode(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    @Test
    void userWithoutPaidSubscriptionMayUseEitherChannel() {
        when(subscriptions.findActiveByUserId("user-1")).thenReturn(Optional.empty());
        assertThatCode(() -> guard.assertCardSubscriptionAllowed("user-1", NOW)).doesNotThrowAnyException();
        assertThatCode(() -> guard.assertPayosPlanPurchaseAllowed("user-1", NOW)).doesNotThrowAnyException();

        current(PlanType.FREE, null, SubscriptionStatus.ACTIVE, null, false);
        assertThatCode(() -> guard.assertCardSubscriptionAllowed("user-1", NOW)).doesNotThrowAnyException();
        assertThatCode(() -> guard.assertPayosPlanPurchaseAllowed("user-1", NOW)).doesNotThrowAnyException();
    }

    @Test
    void runningPayosPeriodBlocksCardSubscriptionAndMessageGivesTheEndDate() {
        Instant end = NOW.plusSeconds(10 * 86400);
        current(PlanType.PRO, BillingChannel.PAYOS, SubscriptionStatus.ACTIVE, end, false);
        assertThatThrownBy(() -> guard.assertCardSubscriptionAllowed("user-1", NOW))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BILLING_CHANNEL_CONFLICT);
                    assertThat(e.getMessage()).contains(end.toString());
                });
        // PayOS user can still renew or upgrade through PayOS.
        assertThatCode(() -> guard.assertPayosPlanPurchaseAllowed("user-1", NOW)).doesNotThrowAnyException();
    }

    @Test
    void legacyPaidSubscriptionWithoutChannelCountsAsPayos() {
        current(PlanType.PRO, null, SubscriptionStatus.ACTIVE, NOW.plusSeconds(86400), false);
        assertCode(() -> guard.assertCardSubscriptionAllowed("user-1", NOW), ErrorCode.BILLING_CHANNEL_CONFLICT);
    }

    @Test
    void expiredPayosPeriodNoLongerBlocksCardSubscription() {
        current(PlanType.PRO, BillingChannel.PAYOS, SubscriptionStatus.ACTIVE, NOW.minusSeconds(60), false);
        assertThatCode(() -> guard.assertCardSubscriptionAllowed("user-1", NOW)).doesNotThrowAnyException();
    }

    @Test
    void runningCardSubscriptionBlocksPayosPlanPurchaseAndNewCardSubscription() {
        current(PlanType.PRO, BillingChannel.STRIPE, SubscriptionStatus.ACTIVE, NOW.plusSeconds(86400), false);
        assertCode(() -> guard.assertPayosPlanPurchaseAllowed("user-1", NOW), ErrorCode.BILLING_CHANNEL_CONFLICT);
        assertCode(() -> guard.assertCardSubscriptionAllowed("user-1", NOW), ErrorCode.ALREADY_SUBSCRIBED);
    }

    @Test
    void cardSubscriptionPastItsPeriodButStillRenewingIsStillRunning() {
        current(PlanType.PRO, BillingChannel.STRIPE, SubscriptionStatus.PAST_DUE, NOW.minusSeconds(60), false);
        assertCode(() -> guard.assertPayosPlanPurchaseAllowed("user-1", NOW), ErrorCode.BILLING_CHANNEL_CONFLICT);
    }

    @Test
    void cardSubscriptionSetToCancelKeepsBlockingUntilThePeriodEnds() {
        current(PlanType.PRO, BillingChannel.STRIPE, SubscriptionStatus.ACTIVE, NOW.plusSeconds(86400), true);
        assertCode(() -> guard.assertPayosPlanPurchaseAllowed("user-1", NOW), ErrorCode.BILLING_CHANNEL_CONFLICT);

        current(PlanType.PRO, BillingChannel.STRIPE, SubscriptionStatus.ACTIVE, NOW.minusSeconds(60), true);
        assertThatCode(() -> guard.assertPayosPlanPurchaseAllowed("user-1", NOW)).doesNotThrowAnyException();
        assertThatCode(() -> guard.assertCardSubscriptionAllowed("user-1", NOW)).doesNotThrowAnyException();
    }

    @Test
    void endedCardSubscriptionDoesNotBlock() {
        current(PlanType.PRO, BillingChannel.STRIPE, SubscriptionStatus.CANCELLED, NOW.minusSeconds(60), false);
        assertThatCode(() -> guard.assertPayosPlanPurchaseAllowed("user-1", NOW)).doesNotThrowAnyException();
        assertThatCode(() -> guard.assertCardSubscriptionAllowed("user-1", NOW)).doesNotThrowAnyException();
    }

    @Test
    void expiredBackToFreeWithLeftoverStripeChannelDoesNotBlock() {
        current(PlanType.FREE, BillingChannel.STRIPE, SubscriptionStatus.ACTIVE, null, false);
        assertThatCode(() -> guard.assertPayosPlanPurchaseAllowed("user-1", NOW)).doesNotThrowAnyException();
        assertThatCode(() -> guard.assertCardSubscriptionAllowed("user-1", NOW)).doesNotThrowAnyException();
    }
}
