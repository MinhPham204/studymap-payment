package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.service.CreatePaymentOrderService;
import com.techmap.payment.application.payment.service.StripeUpgradeSettlementService;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.SubscriptionSnapshot;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.UpgradeOutcome;
import com.techmap.payment.application.subscription.service.CardSubscriptionResolver;
import com.techmap.payment.application.subscription.service.ChangeSubscriptionService;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChangeSubscriptionServiceTest {
    @Mock PlanCatalogPort catalog;
    @Mock SubscriptionRepository subscriptions;
    @Mock SubscriptionBillingPort billing;
    @Mock CreatePaymentOrderService createOrderService;
    @Mock StripeUpgradeSettlementService settlement;
    private ChangeSubscriptionService service;

    private static final Plan PRO = new Plan("PRO_MONTHLY", "Pro", PlanType.PRO, 99000, PeriodUnit.MONTH,
            1, 500, 20, 50, true, true);
    private static final Plan PREMIUM = new Plan("PREMIUM_MONTHLY", "Premium", PlanType.PREMIUM, 180000,
            PeriodUnit.MONTH, 1, 1200, 100, 200, true, true);

    @BeforeEach
    void setUp() {
        service = new ChangeSubscriptionService(catalog, new CardSubscriptionResolver(subscriptions, billing),
                billing, createOrderService, settlement);
        lenient().when(billing.isAvailable()).thenReturn(true);
        lenient().when(catalog.getAllPlans()).thenReturn(List.of(PRO, PREMIUM));
    }

    private SubscriptionDocument cardSubscription(SubscriptionStatus status, boolean cancelAtPeriodEnd) {
        SubscriptionDocument doc = SubscriptionDocument.builder().id("sub-doc").userId("user-1").planType(PlanType.PRO)
                .status(status).billingChannel(BillingChannel.STRIPE).providerSubscriptionId("sub_1")
                .providerCustomerId("cus_1").currentPeriodEnd(Instant.now().plusSeconds(86400))
                .cancelAtPeriodEnd(cancelAtPeriodEnd).active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(doc));
        return doc;
    }

    private static PaymentOrder upgradeOrder(PaymentOrderStatus status, long discount) {
        return new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PLAN_UPGRADE,
                new PaymentOrderSnapshot("PREMIUM_MONTHLY", "Premium", 180000 - discount, "VND", PlanType.PREMIUM,
                        1200, PeriodUnit.MONTH, 1, 100, 200, 180000, "period-pro", discount, discount),
                status, "STRIPE", null, null, null, null, null, null, "key-1", "fp", Instant.now(), Instant.now(), 0L);
    }

    private SubscriptionSnapshot remote(boolean pendingUpdate, String status) {
        return new SubscriptionSnapshot("sub_1", "cus_1", status, false, Instant.now().plusSeconds(86400), pendingUpdate,
                Map.of(), "si_1", "in_1");
    }

    private void readyToUpgrade(long discount) {
        cardSubscription(SubscriptionStatus.ACTIVE, false);
        when(createOrderService.create("user-1", PaymentOrderType.PLAN_UPGRADE, "PREMIUM_MONTHLY", "key-1", "STRIPE"))
                .thenReturn(upgradeOrder(PaymentOrderStatus.PENDING, discount));
        when(billing.retrieveSubscription("sub_1")).thenReturn(remote(false, "active"));
        when(billing.ensurePriceId(any())).thenReturn("price_9");
    }

    private static void assertCode(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    // ---- tu choi truoc moi lan goi Stripe ----

    @Test
    void onlyActiveCardSubscriptionsCanBeUpgraded() {
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        assertCode(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1"),
                ErrorCode.NO_RECURRING_SUBSCRIPTION);

        SubscriptionDocument payos = SubscriptionDocument.builder().id("s").userId("user-1").planType(PlanType.PRO)
                .status(SubscriptionStatus.ACTIVE).billingChannel(BillingChannel.PAYOS)
                .currentPeriodEnd(Instant.now().plusSeconds(60)).active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(payos));
        assertCode(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1"),
                ErrorCode.NO_RECURRING_SUBSCRIPTION);
        verifyNoInteractions(createOrderService, settlement);
    }

    @Test
    void pastDueOrCancelPendingSubscriptionsAreRejectedWithAReasonAndNothingIsCalled() {
        cardSubscription(SubscriptionStatus.PAST_DUE, false);
        assertThatThrownBy(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1"))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE);
                    assertThat(e.getMessage()).contains("update the card");
                });

        cardSubscription(SubscriptionStatus.ACTIVE, true);
        assertThatThrownBy(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1"))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE);
                    assertThat(e.getMessage()).contains("resume renewal");
                });
        verifyNoInteractions(createOrderService, settlement);
        verify(billing, never()).retrieveSubscription(anyString());
    }

    @Test
    void theSamePlanFreePlanOrAnUnknownPlanIsInvalid() {
        cardSubscription(SubscriptionStatus.ACTIVE, false);
        assertCode(() -> service.changeSubscription("user-1", PlanType.PRO, "key-1"), ErrorCode.INVALID_PLAN);
        assertCode(() -> service.changeSubscription("user-1", PlanType.FREE, "key-1"), ErrorCode.INVALID_PLAN);
        assertCode(() -> service.changeSubscription("user-1", PlanType.ENTERPRISE, "key-1"), ErrorCode.INVALID_PLAN);
        verifyNoInteractions(createOrderService, settlement);
    }

    @Test
    void aPlanThatIsNotMoreExpensiveIsRejectedByTheQuoteBeforeAnyStripeCall() {
        // Goi dang dung la PREMIUM, doi sang PRO (re hon): bao gia tu choi o tao order.
        SubscriptionDocument doc = cardSubscription(SubscriptionStatus.ACTIVE, false);
        doc.setPlanType(PlanType.PREMIUM);
        when(createOrderService.create("user-1", PaymentOrderType.PLAN_UPGRADE, "PRO_MONTHLY", "key-1", "STRIPE"))
                .thenThrow(new AppException(ErrorCode.INVALID_PLAN));

        assertCode(() -> service.changeSubscription("user-1", PlanType.PRO, "key-1"), ErrorCode.INVALID_PLAN);

        verify(billing, never()).retrieveSubscription(anyString());
        verify(billing, never()).upgradeSubscription(any(), any(), any(), any());
        verifyNoInteractions(settlement);
    }

    @Test
    void aSecondConcurrentUpgradeIsRefusedByTheHoldBeforeStripeIsTouched() {
        cardSubscription(SubscriptionStatus.ACTIVE, false);
        when(createOrderService.create("user-1", PaymentOrderType.PLAN_UPGRADE, "PREMIUM_MONTHLY", "key-2", "STRIPE"))
                .thenThrow(new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT));

        assertCode(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-2"),
                ErrorCode.PAYMENT_ORDER_CONFLICT);

        verify(billing, never()).addUpgradeCredit(any(), any(), anyLong());
        verify(billing, never()).upgradeSubscription(any(), any(), any(), any());
        verifyNoInteractions(settlement);
    }

    // ---- thanh cong ----

    @Test
    void successCreditsTheDiscountThenChargesTheRemainderThroughOnePendingIfIncompleteUpdate() {
        readyToUpgrade(49500);
        when(billing.upgradeSubscription("sub_1", "si_1", "price_9", "order-1"))
                .thenReturn(new UpgradeOutcome(false, "in_9"));

        var response = service.changeSubscription("user-1", PlanType.PREMIUM, "key-1");

        assertThat(response.orderId()).isEqualTo("order-1");
        assertThat(response.status()).isEqualTo("PENDING_CONFIRMATION");
        InOrder steps = inOrder(billing);
        steps.verify(billing).retrieveSubscription("sub_1");
        ArgumentCaptor<SubscriptionBillingPort.PriceCommand> price =
                ArgumentCaptor.forClass(SubscriptionBillingPort.PriceCommand.class);
        steps.verify(billing).ensurePriceId(price.capture());
        steps.verify(billing).addUpgradeCredit("cus_1", "order-1", 49500);
        steps.verify(billing).upgradeSubscription("sub_1", "si_1", "price_9", "order-1");
        // Price la gia niem yet day du cua goi moi; khau tru di qua credit, khong qua gia.
        assertThat(price.getValue().planCode()).isEqualTo("PREMIUM_MONTHLY");
        assertThat(price.getValue().amountVnd()).isEqualTo(180000);
        verifyNoInteractions(settlement);
    }

    @Test
    void withNoUnusedValueNoCreditIsWritten() {
        readyToUpgrade(0);
        when(billing.upgradeSubscription(any(), any(), any(), any())).thenReturn(new UpgradeOutcome(false, "in_9"));

        service.changeSubscription("user-1", PlanType.PREMIUM, "key-1");

        verify(billing, never()).addUpgradeCredit(any(), any(), anyLong());
        verify(billing).upgradeSubscription("sub_1", "si_1", "price_9", "order-1");
    }

    // ---- that bai ----

    @Test
    void aDeclinedCardKeepsTheOldPlanAndClosesTheUpgradeOnceWithTheCardError() {
        readyToUpgrade(49500);
        when(billing.upgradeSubscription("sub_1", "si_1", "price_9", "order-1"))
                .thenReturn(new UpgradeOutcome(true, "in_9"));

        assertCode(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1"), ErrorCode.CARD_PAYMENT_FAILED);

        verify(settlement).failUpgrade(any(PaymentOrder.class), eq("STRIPE_UPGRADE_PAYMENT_FAILED"), eq("in_9"));
    }

    @Test
    void aProviderErrorMidwayClosesTheUpgradeAndKeepsTheOriginalError() {
        readyToUpgrade(49500);
        when(billing.upgradeSubscription(any(), any(), any(), any()))
                .thenThrow(new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR));

        assertCode(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1"),
                ErrorCode.PAYMENT_PROVIDER_ERROR);

        verify(settlement).failUpgrade(any(PaymentOrder.class), eq("STRIPE_UPGRADE_REQUEST_FAILED"), eq((String) null));
    }

    @Test
    void aFailingCleanupDoesNotHideTheOriginalError() {
        readyToUpgrade(49500);
        AppException original = new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
        when(billing.upgradeSubscription(any(), any(), any(), any())).thenThrow(original);
        doThrow(new IllegalStateException("cleanup failed")).when(settlement).failUpgrade(any(), anyString(), any());

        assertThatThrownBy(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1")).isSameAs(original)
                .hasSuppressedException(new IllegalStateException("cleanup failed"));
    }

    @Test
    void creditFailureAfterTheHoldClosesTheUpgradeBeforeAnythingIsCharged() {
        readyToUpgrade(49500);
        doThrow(new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR)).when(billing)
                .addUpgradeCredit("cus_1", "order-1", 49500);

        assertCode(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1"),
                ErrorCode.PAYMENT_PROVIDER_ERROR);

        verify(billing, never()).upgradeSubscription(any(), any(), any(), any());
        verify(settlement).failUpgrade(any(PaymentOrder.class), eq("STRIPE_UPGRADE_REQUEST_FAILED"), eq((String) null));
    }

    @Test
    void aSubscriptionWithAnUnresolvedPendingUpdateCannotStartAnotherUpgrade() {
        cardSubscription(SubscriptionStatus.ACTIVE, false);
        when(createOrderService.create(any(), any(), any(), any(), any()))
                .thenReturn(upgradeOrder(PaymentOrderStatus.PENDING, 49500));
        when(billing.retrieveSubscription("sub_1")).thenReturn(remote(true, "active"));

        assertCode(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1"),
                ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE);

        verify(billing, never()).addUpgradeCredit(any(), any(), anyLong());
        verify(settlement).failUpgrade(any(PaymentOrder.class), eq("STRIPE_UPGRADE_REQUEST_FAILED"), eq((String) null));
    }

    // ---- lap lai yeu cau ----

    @Test
    void replayingAFinishedUpgradeReportsItAndReplayingAClosedOneIsAConflict() {
        cardSubscription(SubscriptionStatus.ACTIVE, false);
        when(createOrderService.create(any(), any(), any(), any(), any()))
                .thenReturn(upgradeOrder(PaymentOrderStatus.FULFILLED, 49500))
                .thenReturn(upgradeOrder(PaymentOrderStatus.EXPIRED, 49500));

        var done = service.changeSubscription("user-1", PlanType.PREMIUM, "key-1");
        assertThat(done.status()).isEqualTo("FULFILLED");
        assertCode(() -> service.changeSubscription("user-1", PlanType.PREMIUM, "key-1"),
                ErrorCode.PAYMENT_ORDER_CONFLICT);

        verify(billing, never()).retrieveSubscription(anyString());
        verify(billing, never()).upgradeSubscription(any(), any(), any(), any());
        verifyNoInteractions(settlement);
    }
}
