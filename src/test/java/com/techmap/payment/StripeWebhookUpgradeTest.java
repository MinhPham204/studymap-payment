package com.techmap.payment;

import com.techmap.payment.application.payment.port.out.OrderCodeGeneratorPort;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.PaymentFulfillmentService;
import com.techmap.payment.application.payment.service.StripeInvoiceFulfiller;
import com.techmap.payment.application.payment.service.StripeUpgradeSettlementService;
import com.techmap.payment.application.payment.service.StripeWebhookService;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.BillingEvent;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.InvoiceSnapshot;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeWebhookEventDocument;
import com.techmap.payment.infrastructure.stripe.StripeWebhookEventRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Webhook cho nang cap bang the: hoa don subscription_update, that bai va pending update het han. */
@ExtendWith(MockitoExtension.class)
class StripeWebhookUpgradeTest {
    @Mock SubscriptionBillingPort billing;
    @Mock StripeWebhookEventRepository events;
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock PaymentFulfillmentService fulfillment;
    @Mock SubscriptionRepository subscriptions;
    @Mock EntitlementPeriodRepository periods;
    @Mock OrderCodeGeneratorPort orderCodes;
    @Mock PaymentOutboxRepository outbox;
    @Mock StripeCustomerRefRepository customerRefs;
    @Mock StripeUpgradeSettlementService upgrades;
    private StripeWebhookService service;

    private static final Instant START = Instant.parse("2026-12-10T00:00:00Z");
    private static final Instant END = Instant.parse("2027-01-10T00:00:00Z");

    @BeforeEach
    void setUp() {
        service = new StripeWebhookService(billing, events, orderPersistence,
                new StripeInvoiceFulfiller(fulfillment, subscriptions), subscriptions, periods, orderCodes, outbox,
                customerRefs, upgrades);
        lenient().when(billing.isAvailable()).thenReturn(true);
        lenient().when(events.save(any())).thenAnswer(call -> call.getArgument(0));
        lenient().when(subscriptions.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private void deliver(String type, String objectId) {
        when(billing.verifyWebhook("payload", "sig")).thenReturn(new BillingEvent("evt_1", type, objectId));
    }

    private StripeWebhookEventDocument lastEvent() {
        ArgumentCaptor<StripeWebhookEventDocument> saved = ArgumentCaptor.forClass(StripeWebhookEventDocument.class);
        verify(events, org.mockito.Mockito.atLeastOnce()).save(saved.capture());
        return saved.getAllValues().getLast();
    }

    private static InvoiceSnapshot upgradeInvoice(String status, long amountPaid) {
        return new InvoiceSnapshot("in_9", "cus_1", "sub_1", "subscription_update", status, amountPaid, "vnd",
                START.plusSeconds(5), START, END, Map.of());
    }

    private static PaymentOrder pendingUpgrade(String provider) {
        return new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PLAN_UPGRADE,
                new PaymentOrderSnapshot("PREMIUM_MONTHLY", "Premium", 130500, "VND", PlanType.PREMIUM, 1200,
                        PeriodUnit.MONTH, 1, 100, 200, 180000, "period-pro", 49500, 49500),
                PaymentOrderStatus.PENDING, provider, null, null, null, null, null, null, "key-1", "fp",
                Instant.now(), Instant.now(), 0L);
    }

    private SubscriptionDocument card() {
        SubscriptionDocument doc = SubscriptionDocument.builder().id("sub-doc").userId("user-1").planType(PlanType.PRO)
                .status(SubscriptionStatus.ACTIVE).billingChannel(BillingChannel.STRIPE)
                .providerSubscriptionId("sub_1").providerCustomerId("cus_1").active(true).build();
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(doc));
        return doc;
    }

    // ---- invoice.paid cho nang cap ----

    @Test
    void paidUpgradeInvoiceIsLinkedToThePendingUpgradeOrderAndFulfilledForTheDueAmount() {
        deliver("invoice.paid", "in_9");
        when(billing.retrieveInvoice("in_9")).thenReturn(upgradeInvoice("paid", 130500));
        card();
        when(orderPersistence.findByUserIdAndStatusAndOrderType("user-1", PaymentOrderStatus.PENDING,
                PaymentOrderType.PLAN_UPGRADE)).thenReturn(Optional.of(pendingUpgrade("STRIPE")));
        when(fulfillment.fulfill(any())).thenReturn("FULFILLED");

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        ArgumentCaptor<PaymentGatewayPort.PaymentNotification> notification =
                ArgumentCaptor.forClass(PaymentGatewayPort.PaymentNotification.class);
        verify(fulfillment).fulfill(notification.capture());
        var n = notification.getValue();
        assertThat(n.orderCode()).isEqualTo(123);
        assertThat(n.amountVnd()).isEqualTo(130500);
        assertThat(n.provider()).isEqualTo("STRIPE");
        assertThat(n.providerTransactionId()).isEqualTo("in_9");
        assertThat(n.periodStart()).isEqualTo(START);
        assertThat(n.periodEnd()).isEqualTo(END);
        assertThat(lastEvent().getFailureReason()).isEqualTo("FULFILLED");
        verify(upgrades, never()).failUpgrade(any(), anyString(), any());
    }

    @Test
    void anUpgradeWhoseCreditCoversEverythingIsFulfilledWithAZeroAmount() {
        deliver("invoice.paid", "in_9");
        PaymentOrder free = new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PLAN_UPGRADE,
                new PaymentOrderSnapshot("PREMIUM_MONTHLY", "Premium", 0, "VND", PlanType.PREMIUM, 1200,
                        PeriodUnit.MONTH, 1, 100, 200, 180000, "period-pro", 180000, 180000),
                PaymentOrderStatus.PENDING, "STRIPE", null, null, null, null, null, null, "key-1", "fp",
                Instant.now(), Instant.now(), 0L);
        when(billing.retrieveInvoice("in_9")).thenReturn(upgradeInvoice("paid", 0));
        card();
        when(orderPersistence.findByUserIdAndStatusAndOrderType(any(), any(), any())).thenReturn(Optional.of(free));
        when(fulfillment.fulfill(any())).thenReturn("FULFILLED");

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        ArgumentCaptor<PaymentGatewayPort.PaymentNotification> notification =
                ArgumentCaptor.forClass(PaymentGatewayPort.PaymentNotification.class);
        verify(fulfillment).fulfill(notification.capture());
        assertThat(notification.getValue().amountVnd()).isZero();
    }

    @Test
    void anUpgradeInvoiceWithoutAPendingOrderOfThatUserIsNotFulfilled() {
        deliver("invoice.paid", "in_9");
        when(billing.retrieveInvoice("in_9")).thenReturn(upgradeInvoice("paid", 130500));
        card();
        when(orderPersistence.findByUserIdAndStatusAndOrderType(any(), any(), any())).thenReturn(Optional.empty());

        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("NO_PENDING_UPGRADE_ORDER");
        verify(fulfillment, never()).fulfill(any());
    }

    @Test
    void anUpgradeInvoiceForADifferentCustomerOrAPayosOrderIsNotFulfilled() {
        deliver("invoice.paid", "in_9");
        when(billing.retrieveInvoice("in_9")).thenReturn(new InvoiceSnapshot("in_9", "cus_OTHER", "sub_1",
                "subscription_update", "paid", 130500, "vnd", START, START, END, Map.of()));
        card();
        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("CUSTOMER_MISMATCH");

        when(events.findByEventId("evt_1")).thenReturn(Optional.empty());
        when(billing.retrieveInvoice("in_9")).thenReturn(upgradeInvoice("paid", 130500));
        when(orderPersistence.findByUserIdAndStatusAndOrderType(any(), any(), any()))
                .thenReturn(Optional.of(pendingUpgrade("PAYOS")));
        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("ORDER_PROVIDER_MISMATCH");
        verify(fulfillment, never()).fulfill(any());
    }

    // ---- invoice.payment_failed cho nang cap ----

    @Test
    void aFailedUpgradePaymentClosesTheUpgradeOnceAndDoesNotTouchTheSubscriptionState() {
        deliver("invoice.payment_failed", "in_9");
        when(billing.retrieveInvoice("in_9")).thenReturn(upgradeInvoice("open", 0));
        SubscriptionDocument doc = card();
        PaymentOrder order = pendingUpgrade("STRIPE");
        when(orderPersistence.findByUserIdAndStatusAndOrderType("user-1", PaymentOrderStatus.PENDING,
                PaymentOrderType.PLAN_UPGRADE)).thenReturn(Optional.of(order));
        when(upgrades.failUpgrade(order, "STRIPE_UPGRADE_PAYMENT_FAILED", "in_9")).thenReturn(true);

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        assertThat(lastEvent().getFailureReason()).isEqualTo("UPGRADE_FAILED");
        assertThat(doc.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(doc.getPlanType()).isEqualTo(PlanType.PRO);
        verify(subscriptions, never()).save(any());
        verify(outbox, never()).save(any());
    }

    @Test
    void aFailureEventAfterTheUpgradeWasAlreadyClosedOrPaidChangesNothing() {
        deliver("invoice.payment_failed", "in_9");
        card();
        PaymentOrder order = pendingUpgrade("STRIPE");
        when(billing.retrieveInvoice("in_9")).thenReturn(upgradeInvoice("open", 0));
        when(orderPersistence.findByUserIdAndStatusAndOrderType(any(), any(), any())).thenReturn(Optional.of(order));
        when(upgrades.failUpgrade(order, "STRIPE_UPGRADE_PAYMENT_FAILED", "in_9")).thenReturn(false);
        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("NO_PENDING_UPGRADE");

        when(events.findByEventId("evt_1")).thenReturn(Optional.empty());
        when(billing.retrieveInvoice("in_9")).thenReturn(upgradeInvoice("paid", 130500));
        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("INVOICE_ALREADY_PAID");

        when(events.findByEventId("evt_1")).thenReturn(Optional.empty());
        when(billing.retrieveInvoice("in_9")).thenReturn(upgradeInvoice("open", 0));
        when(orderPersistence.findByUserIdAndStatusAndOrderType(any(), any(), any())).thenReturn(Optional.empty());
        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("NO_PENDING_UPGRADE");
    }

    // ---- pending update het han ----

    @Test
    void anExpiredPendingUpdateClosesTheUpgradeWithoutVoidingAnythingItself() {
        deliver("customer.subscription.pending_update_expired", "sub_1");
        card();
        PaymentOrder order = pendingUpgrade("STRIPE");
        when(orderPersistence.findByUserIdAndStatusAndOrderType("user-1", PaymentOrderStatus.PENDING,
                PaymentOrderType.PLAN_UPGRADE)).thenReturn(Optional.of(order));
        when(upgrades.failUpgrade(order, "STRIPE_PENDING_UPDATE_EXPIRED", null)).thenReturn(true);

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        assertThat(lastEvent().getFailureReason()).isEqualTo("UPGRADE_EXPIRED");
        verify(upgrades).failUpgrade(order, "STRIPE_PENDING_UPDATE_EXPIRED", null);
    }

    @Test
    void anExpiredUpdateWithNothingPendingOrAnUnknownSubscriptionIsHarmless() {
        deliver("customer.subscription.pending_update_expired", "sub_1");
        card();
        when(orderPersistence.findByUserIdAndStatusAndOrderType(any(), any(), any())).thenReturn(Optional.empty());
        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("NO_PENDING_UPGRADE");

        when(events.findByEventId("evt_1")).thenReturn(Optional.empty());
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.empty());
        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("SUBSCRIPTION_NOT_FOUND");
        verify(upgrades, never()).failUpgrade(any(), eq("STRIPE_PENDING_UPDATE_EXPIRED"), any());
    }
}
