package com.techmap.payment;

import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.PaymentFulfillmentService;
import com.techmap.payment.application.payment.service.PaymentOrderReconciliationJob;
import com.techmap.payment.application.payment.service.StripeInvoiceFulfiller;
import com.techmap.payment.application.payment.service.StripeOrderReconciler;
import com.techmap.payment.application.payment.service.StripeUpgradeSettlementService;
import com.techmap.payment.application.payment.service.CreatePaymentOrderService;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.CheckoutSessionSnapshot;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.InvoiceSnapshot;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.SubscriptionSnapshot;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StripeOrderReconcilerTest {
    @Mock SubscriptionBillingPort billing;
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock SubscriptionRepository subscriptions;
    @Mock PaymentFulfillmentService fulfillment;
    @Mock StripeUpgradeSettlementService upgrades;
    private StripeOrderReconciler reconciler;

    private static final Instant START = Instant.parse("2026-12-10T00:00:00Z");

    @BeforeEach
    void setUp() {
        reconciler = new StripeOrderReconciler(billing, orderPersistence, subscriptions,
                new StripeInvoiceFulfiller(fulfillment, subscriptions), upgrades);
        lenient().when(billing.isAvailable()).thenReturn(true);
        lenient().when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private static PaymentOrder order(PaymentOrderType type, Instant createdAt, String paymentLinkId,
                                      Instant linkExpiresAt, String fingerprint) {
        return new PaymentOrder("order-1", 123, "user-1", type,
                new PaymentOrderSnapshot("PREMIUM_MONTHLY", "Premium", 130500, "VND", PlanType.PREMIUM, 1200,
                        PeriodUnit.MONTH, 1, 100, 200, 180000, "period-pro", 49500, 49500),
                PaymentOrderStatus.PENDING, "STRIPE", paymentLinkId, null, linkExpiresAt, null, null, null,
                "key-1", fingerprint, createdAt, createdAt, 0L);
    }

    private static PaymentOrder stuckUpgrade() {
        return order(PaymentOrderType.PLAN_UPGRADE, Instant.now().minusSeconds(3600), null, null, "fp");
    }

    private void cardSubscription() {
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(SubscriptionDocument.builder()
                .id("sub-doc").userId("user-1").planType(PlanType.PRO).billingChannel(BillingChannel.STRIPE)
                .providerSubscriptionId("sub_1").providerCustomerId("cus_1").active(true).build()));
    }

    private void remote(boolean pendingUpdate, String latestInvoiceId) {
        when(billing.retrieveSubscription("sub_1")).thenReturn(new SubscriptionSnapshot("sub_1", "cus_1", "active",
                false, START.plusSeconds(86400), pendingUpdate, Map.of(), "si_1", latestInvoiceId));
    }

    private static InvoiceSnapshot invoice(String reason, String status) {
        return new InvoiceSnapshot("in_9", "cus_1", "sub_1", reason, status, 130500, "vnd", START, START,
                START.plusSeconds(86400 * 30), Map.of());
    }

    // ---- nang cap bi ket ----

    @Test
    void aRecentUpgradeIsLeftAloneBecauseItIsStillInFlight() {
        reconciler.reconcile(order(PaymentOrderType.PLAN_UPGRADE, Instant.now().minusSeconds(60), null, null, "fp"));

        verifyNoInteractions(upgrades, fulfillment);
        verify(billing, never()).retrieveSubscription(anyString());
    }

    @Test
    void aPaidUpgradeInvoiceWhoseWebhookWasLostIsFulfilledByReconciliation() {
        cardSubscription();
        remote(false, "in_9");
        when(billing.retrieveInvoice("in_9")).thenReturn(invoice("subscription_update", "paid"));
        when(fulfillment.fulfill(any())).thenReturn("FULFILLED");

        reconciler.reconcile(stuckUpgrade());

        ArgumentCaptor<PaymentGatewayPort.PaymentNotification> notification =
                ArgumentCaptor.forClass(PaymentGatewayPort.PaymentNotification.class);
        verify(fulfillment).fulfill(notification.capture());
        assertThat(notification.getValue().orderCode()).isEqualTo(123);
        assertThat(notification.getValue().amountVnd()).isEqualTo(130500);
        verifyNoInteractions(upgrades);
    }

    @Test
    void anOpenUpgradeInvoiceIsVoidedAndTheUpgradeClosed() {
        cardSubscription();
        remote(true, "in_9");
        when(billing.retrieveInvoice("in_9")).thenReturn(invoice("subscription_update", "open"));
        PaymentOrder order = stuckUpgrade();

        reconciler.reconcile(order);

        verify(upgrades).failUpgrade(order, "STRIPE_UPGRADE_RECONCILED_UNPAID", "in_9");
        verifyNoInteractions(fulfillment);
    }

    @Test
    void whenTheUpgradeNeverReachedStripeTheLatestInvoiceIsUnrelatedAndNothingIsVoided() {
        cardSubscription();
        remote(false, "in_old");
        when(billing.retrieveInvoice("in_old")).thenReturn(invoice("subscription_cycle", "paid"));
        PaymentOrder order = stuckUpgrade();

        reconciler.reconcile(order);

        verify(upgrades).failUpgrade(order, "STRIPE_UPGRADE_RECONCILED_UNPAID", null);
        verifyNoInteractions(fulfillment);
    }

    @Test
    void aVoidedUpgradeInvoiceClosesTheUpgradeWithoutVoidingAgain() {
        cardSubscription();
        remote(false, "in_9");
        when(billing.retrieveInvoice("in_9")).thenReturn(invoice("subscription_update", "void"));
        PaymentOrder order = stuckUpgrade();

        reconciler.reconcile(order);

        verify(upgrades).failUpgrade(order, "STRIPE_UPGRADE_RECONCILED_UNPAID", null);
    }

    @Test
    void anUpgradeWithoutAnyStripeSubscriptionIsClosed() {
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        PaymentOrder order = stuckUpgrade();

        reconciler.reconcile(order);

        verify(upgrades).failUpgrade(order, "STRIPE_UPGRADE_RECONCILED_NO_SUBSCRIPTION", null);
    }

    @Test
    void nothingIsReconciledWhileTheChannelIsOffOrForOrdersThatAreNotPending() {
        when(billing.isAvailable()).thenReturn(false);
        reconciler.reconcile(stuckUpgrade());
        verifyNoInteractions(upgrades, fulfillment);

        when(billing.isAvailable()).thenReturn(true);
        PaymentOrder fulfilled = stuckUpgrade();
        PaymentOrder done = new PaymentOrder(fulfilled.id(), fulfilled.orderCode(), fulfilled.userId(),
                fulfilled.orderType(), fulfilled.productSnapshot(), PaymentOrderStatus.FULFILLED, "STRIPE", null, null,
                null, null, null, null, "key-1", "fp", fulfilled.createdAt(), fulfilled.updatedAt(), 1L);
        reconciler.reconcile(done);
        verifyNoInteractions(upgrades, fulfillment);
    }

    // ---- order dang ky (checkout) ----

    @Test
    void aCheckoutOrderIsExpiredOnlyAfterStripeConfirmsTheSessionExpired() {
        PaymentOrder order = order(PaymentOrderType.PRO_PERIOD, Instant.now().minusSeconds(7200), "cs_1",
                Instant.now().minusSeconds(600), "PRO_PERIOD:PRO_MONTHLY:STRIPE");
        when(billing.retrieveCheckoutSession("cs_1")).thenReturn(
                new CheckoutSessionSnapshot("cs_1", "cus_1", null, "order-1", "user-1", "expired"));

        reconciler.reconcile(order);

        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().status()).isEqualTo(PaymentOrderStatus.EXPIRED);
        assertThat(saved.getValue().reviewReason()).isEqualTo("STRIPE_CHECKOUT_EXPIRED");
    }

    @Test
    void aCompletedOrStillOpenCheckoutIsLeftToTheWebhookAndAnUnexpiredLinkIsNotEvenChecked() {
        PaymentOrder past = order(PaymentOrderType.PRO_PERIOD, Instant.now().minusSeconds(7200), "cs_1",
                Instant.now().minusSeconds(600), "PRO_PERIOD:PRO_MONTHLY:STRIPE");
        when(billing.retrieveCheckoutSession("cs_1")).thenReturn(
                new CheckoutSessionSnapshot("cs_1", "cus_1", "sub_1", "order-1", "user-1", "complete"));
        reconciler.reconcile(past);

        PaymentOrder live = order(PaymentOrderType.PRO_PERIOD, Instant.now().minusSeconds(60), "cs_2",
                Instant.now().plusSeconds(600), "PRO_PERIOD:PRO_MONTHLY:STRIPE");
        reconciler.reconcile(live);

        verify(orderPersistence, never()).save(any());
        verify(billing, never()).retrieveCheckoutSession("cs_2");
    }

    @Test
    void anOrderThatNeverGotAPaymentSessionIsClosedAfterAnHourButRenewalOrdersAreNeverTouched() {
        PaymentOrder orphan = order(PaymentOrderType.PRO_PERIOD, Instant.now().minusSeconds(7200), null, null,
                "PRO_PERIOD:PRO_MONTHLY:STRIPE");
        reconciler.reconcile(orphan);
        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().reviewReason()).isEqualTo("STRIPE_CHECKOUT_NOT_CREATED");

        PaymentOrder renewal = order(PaymentOrderType.PRO_PERIOD, Instant.now().minusSeconds(86400), null, null,
                "PRO_PERIOD:PRO_MONTHLY:STRIPE:RENEWAL");
        reconciler.reconcile(renewal);
        PaymentOrder fresh = order(PaymentOrderType.PRO_PERIOD, Instant.now().minusSeconds(60), null, null,
                "PRO_PERIOD:PRO_MONTHLY:STRIPE");
        reconciler.reconcile(fresh);

        verify(orderPersistence).save(any()); // chi order mo coi o tren
    }

    // ---- job dinh tuyen theo provider ----

    @Test
    void theJobSendsStripeOrdersToTheStripeReconcilerAndNeverToPayos() {
        PaymentOrderRepository orderRepository = mock(PaymentOrderRepository.class);
        PaymentGatewayPort payos = mock(PaymentGatewayPort.class);
        StripeOrderReconciler stripeReconciler = mock(StripeOrderReconciler.class);
        var job = new PaymentOrderReconciliationJob(orderRepository, orderPersistence, payos, fulfillment,
                mock(CreatePaymentOrderService.class), stripeReconciler);
        ReflectionTestUtils.setField(job, "minimumAgeSeconds", 30L);
        PaymentOrderDocument stripeOrder = PaymentOrderDocument.builder().id("order-1").orderCode(123L).userId("user-1")
                .orderType(PaymentOrderType.PLAN_UPGRADE).status(PaymentOrderStatus.PENDING).provider("STRIPE")
                .productSnapshot(stuckUpgrade().productSnapshot()).requestKey("key-1").build();
        when(orderRepository.findTop100ByStatusInAndCreatedAtBeforeOrderByCreatedAtAsc(any(), any()))
                .thenReturn(List.of(stripeOrder));

        job.reconcileOnce();

        verify(stripeReconciler).reconcile(any(PaymentOrder.class));
        verifyNoInteractions(payos);
    }
}
