package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.service.BillingPortalService;
import com.techmap.payment.application.subscription.service.CancelSubscriptionService;
import com.techmap.payment.application.subscription.service.CardSubscriptionResolver;
import com.techmap.payment.application.subscription.service.ResumeSubscriptionService;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Huy gia han, bat lai gia han va trang quan ly the cua subscription the. */
@ExtendWith(MockitoExtension.class)
class CardSubscriptionManagementTest {
    @Mock SubscriptionRepository subscriptions;
    @Mock SubscriptionBillingPort billing;
    private CancelSubscriptionService cancel;
    private ResumeSubscriptionService resume;
    private BillingPortalService portal;

    @BeforeEach
    void setUp() {
        var resolver = new CardSubscriptionResolver(subscriptions, billing);
        cancel = new CancelSubscriptionService(resolver, billing, subscriptions);
        resume = new ResumeSubscriptionService(resolver, billing, subscriptions);
        portal = new BillingPortalService(resolver, billing);
        lenient().when(billing.isAvailable()).thenReturn(true);
        lenient().when(subscriptions.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private SubscriptionDocument card(SubscriptionStatus status, Instant periodEnd, boolean cancelAtPeriodEnd) {
        SubscriptionDocument doc = SubscriptionDocument.builder().id("sub-doc").userId("user-1")
                .planType(PlanType.PRO).status(status).billingChannel(BillingChannel.STRIPE)
                .providerSubscriptionId("sub_1").providerCustomerId("cus_1")
                .currentPeriodEnd(periodEnd).cancelAtPeriodEnd(cancelAtPeriodEnd).active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(doc));
        return doc;
    }

    private static void assertCode(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    // ---- huy cuoi ky ----

    @Test
    void cancelSetsCancelAtPeriodEndAtTheProviderAndKeepsBenefitsUntilTheEnd() {
        Instant end = Instant.now().plusSeconds(86400);
        SubscriptionDocument doc = card(SubscriptionStatus.ACTIVE, end, false);

        cancel.cancelSubscription("user-1");

        verify(billing).setCancelAtPeriodEnd("sub_1", true);
        assertThat(doc.isCancelAtPeriodEnd()).isTrue();
        assertThat(doc.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(doc.getPlanType()).isEqualTo(PlanType.PRO);
        assertThat(doc.getCurrentPeriodEnd()).isEqualTo(end);
        verify(subscriptions).save(doc);
    }

    @Test
    void cancelIsIdempotentAndAlsoWorksWhilePastDue() {
        SubscriptionDocument already = card(SubscriptionStatus.ACTIVE, Instant.now().plusSeconds(60), true);
        cancel.cancelSubscription("user-1");
        verify(billing, never()).setCancelAtPeriodEnd(anyString(), anyBoolean());
        verify(subscriptions, never()).save(any());
        assertThat(already.isCancelAtPeriodEnd()).isTrue();

        SubscriptionDocument pastDue = card(SubscriptionStatus.PAST_DUE, Instant.now().plusSeconds(60), false);
        cancel.cancelSubscription("user-1");
        verify(billing).setCancelAtPeriodEnd("sub_1", true);
        assertThat(pastDue.isCancelAtPeriodEnd()).isTrue();
    }

    @Test
    void usersWithoutACardSubscriptionCannotCancelOrResume() {
        // Khong co subscription, FREE, hoac goi tra phi qua PayOS.
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        assertCode(() -> cancel.cancelSubscription("user-1"), ErrorCode.NO_RECURRING_SUBSCRIPTION);
        assertCode(() -> resume.resumeSubscription("user-1"), ErrorCode.NO_RECURRING_SUBSCRIPTION);

        SubscriptionDocument payos = SubscriptionDocument.builder().id("s").userId("user-1").planType(PlanType.PRO)
                .status(SubscriptionStatus.ACTIVE).billingChannel(BillingChannel.PAYOS)
                .currentPeriodEnd(Instant.now().plusSeconds(60)).active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(payos));
        assertCode(() -> cancel.cancelSubscription("user-1"), ErrorCode.NO_RECURRING_SUBSCRIPTION);

        SubscriptionDocument legacy = SubscriptionDocument.builder().id("s").userId("user-1").planType(PlanType.PRO)
                .status(SubscriptionStatus.ACTIVE).currentPeriodEnd(Instant.now().plusSeconds(60)).active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(legacy));
        assertCode(() -> cancel.cancelSubscription("user-1"), ErrorCode.NO_RECURRING_SUBSCRIPTION);

        SubscriptionDocument free = SubscriptionDocument.builder().id("s").userId("user-1").planType(PlanType.FREE)
                .status(SubscriptionStatus.ACTIVE).billingChannel(BillingChannel.STRIPE)
                .providerSubscriptionId("sub_1").active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(free));
        assertCode(() -> cancel.cancelSubscription("user-1"), ErrorCode.NO_RECURRING_SUBSCRIPTION);
        verify(billing, never()).setCancelAtPeriodEnd(anyString(), anyBoolean());
    }

    @Test
    void cancelWhenTheChannelIsOffReportsFeaturePending() {
        when(billing.isAvailable()).thenReturn(false);
        assertCode(() -> cancel.cancelSubscription("user-1"), ErrorCode.FEATURE_PENDING);
        verify(subscriptions, never()).findByUserIdAndActiveTrue(anyString());
    }

    @Test
    void aProviderFailureLeavesTheLocalStateUnchanged() {
        SubscriptionDocument doc = card(SubscriptionStatus.ACTIVE, Instant.now().plusSeconds(60), false);
        org.mockito.Mockito.doThrow(new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR)).when(billing)
                .setCancelAtPeriodEnd("sub_1", true);

        assertCode(() -> cancel.cancelSubscription("user-1"), ErrorCode.PAYMENT_PROVIDER_ERROR);
        assertThat(doc.isCancelAtPeriodEnd()).isFalse();
        verify(subscriptions, never()).save(any());
    }

    // ---- bat lai gia han ----

    @Test
    void resumeClearsTheCancelFlagBeforeThePeriodEnds() {
        SubscriptionDocument doc = card(SubscriptionStatus.ACTIVE, Instant.now().plusSeconds(86400), true);

        resume.resumeSubscription("user-1");

        verify(billing).setCancelAtPeriodEnd("sub_1", false);
        assertThat(doc.isCancelAtPeriodEnd()).isFalse();
        verify(subscriptions).save(doc);
    }

    @Test
    void resumeWithNothingToResumeIsANoOp() {
        card(SubscriptionStatus.ACTIVE, Instant.now().plusSeconds(86400), false);
        resume.resumeSubscription("user-1");
        verify(billing, never()).setCancelAtPeriodEnd(anyString(), anyBoolean());
        verify(subscriptions, never()).save(any());
    }

    @Test
    void aCancelledSubscriptionCannotBeResumedEvenWithinItsPeriod() {
        card(SubscriptionStatus.CANCELLED, Instant.now().plusSeconds(86400), false);
        assertCode(() -> resume.resumeSubscription("user-1"), ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE);
        verify(billing, never()).setCancelAtPeriodEnd(anyString(), anyBoolean());
    }

    @Test
    void resumeAfterThePeriodHasEndedIsRejected() {
        card(SubscriptionStatus.ACTIVE, Instant.now().minusSeconds(60), true);
        assertCode(() -> resume.resumeSubscription("user-1"), ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE);
        verify(billing, never()).setCancelAtPeriodEnd(anyString(), anyBoolean());
    }

    // ---- trang quan ly the ----

    @Test
    void portalUsesTheCustomerStoredForTheCallerAndNothingFromTheClient() {
        card(SubscriptionStatus.ACTIVE, Instant.now().plusSeconds(86400), false);
        when(billing.createPortalSession("cus_1")).thenReturn("https://billing.stripe.test/p/session/bps_1");

        assertThat(portal.createPortalUrl("user-1")).isEqualTo("https://billing.stripe.test/p/session/bps_1");
        verify(billing).createPortalSession("cus_1");
    }

    @Test
    void portalIsStillAvailableToACardCustomerWhoseSubscriptionHasLapsed() {
        SubscriptionDocument lapsed = SubscriptionDocument.builder().id("s").userId("user-1").planType(PlanType.FREE)
                .status(SubscriptionStatus.ACTIVE).billingChannel(BillingChannel.STRIPE)
                .providerCustomerId("cus_1").active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(lapsed));
        when(billing.createPortalSession("cus_1")).thenReturn("https://billing.stripe.test/p/session/bps_2");

        assertThat(portal.createPortalUrl("user-1")).endsWith("bps_2");
    }

    @Test
    void portalIsRefusedForUsersWhoNeverPaidByCard() {
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        assertCode(() -> portal.createPortalUrl("user-1"), ErrorCode.NO_RECURRING_SUBSCRIPTION);

        SubscriptionDocument payos = SubscriptionDocument.builder().id("s").userId("user-1").planType(PlanType.PRO)
                .status(SubscriptionStatus.ACTIVE).billingChannel(BillingChannel.PAYOS).active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(payos));
        assertCode(() -> portal.createPortalUrl("user-1"), ErrorCode.NO_RECURRING_SUBSCRIPTION);

        SubscriptionDocument noCustomer = SubscriptionDocument.builder().id("s").userId("user-1").planType(PlanType.PRO)
                .status(SubscriptionStatus.ACTIVE).billingChannel(BillingChannel.STRIPE).active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(noCustomer));
        assertCode(() -> portal.createPortalUrl("user-1"), ErrorCode.NO_RECURRING_SUBSCRIPTION);
        verify(billing, never()).createPortalSession(anyString());
    }
}
