package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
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
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.SubscriptionSnapshot;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefDocument;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeWebhookEventDocument;
import com.techmap.payment.infrastructure.stripe.StripeWebhookEventRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StripeWebhookServiceTest {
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

    private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

    @BeforeEach
    void setUp() {
        service = new StripeWebhookService(billing, events, orderPersistence,
                new StripeInvoiceFulfiller(fulfillment, subscriptions), subscriptions, periods,
                orderCodes, outbox, customerRefs, upgrades);
        lenient().when(billing.isAvailable()).thenReturn(true);
        lenient().when(events.save(any())).thenAnswer(call -> call.getArgument(0));
        lenient().when(subscriptions.save(any())).thenAnswer(call -> call.getArgument(0));
        lenient().when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private void deliver(String type, String objectId) {
        when(billing.verifyWebhook("payload", "sig")).thenReturn(new BillingEvent("evt_1", type, objectId));
    }

    private StripeWebhookEventDocument lastEvent() {
        ArgumentCaptor<StripeWebhookEventDocument> saved = ArgumentCaptor.forClass(StripeWebhookEventDocument.class);
        verify(events, org.mockito.Mockito.atLeastOnce()).save(saved.capture());
        return saved.getAllValues().getLast();
    }

    private static InvoiceSnapshot invoice(String id, String reason, String status, long amount) {
        return new InvoiceSnapshot(id, "cus_1", "sub_1", reason, status, amount, "vnd", START.plusSeconds(60),
                START, END, Map.of("orderId", "order-1", "userId", "user-1"));
    }

    private static PaymentOrder order(String id, long code, String provider, PaymentOrderType type,
                                      PaymentOrderSnapshot snapshot) {
        return new PaymentOrder(id, code, "user-1", type, snapshot, PaymentOrderStatus.PENDING, provider,
                "cs_1", "https://checkout.stripe.test/c/cs_1", null, null, null, null, "key-1", "fp",
                Instant.now(), Instant.now(), 0L);
    }

    private static PaymentOrderSnapshot proSnapshot() {
        return new PaymentOrderSnapshot("PRO_MONTHLY", "Pro", 99000, "VND", PlanType.PRO, 500, PeriodUnit.MONTH, 1,
                20, 50);
    }

    private static SubscriptionDocument subscriptionDoc(PlanType plan, SubscriptionStatus status) {
        return SubscriptionDocument.builder().id("sub-doc").userId("user-1").planType(plan).status(status)
                .providerSubscriptionId("sub_1").providerCustomerId("cus_1").billingChannel(BillingChannel.STRIPE)
                .currentPeriodStart(START).currentPeriodEnd(END).active(true).build();
    }

    // ---- 5.1 chu ky, idempotency, loai su kien ----

    @Test
    void channelOffIsServiceUnavailableAndTheSignatureIsNotEvenChecked() {
        when(billing.isAvailable()).thenReturn(false);

        assertThatThrownBy(() -> service.process("payload", "sig")).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BILLING_CHANNEL_UNAVAILABLE));
        verify(billing, never()).verifyWebhook(any(), any());
        verify(events, never()).save(any());
    }

    @Test
    void invalidSignatureChangesNothing() {
        when(billing.verifyWebhook("payload", "bad")).thenThrow(new AppException(ErrorCode.PAYMENT_SIGNATURE_INVALID));

        assertThatThrownBy(() -> service.process("payload", "bad")).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_SIGNATURE_INVALID));
        verify(events, never()).save(any());
        verify(fulfillment, never()).fulfill(any());
    }

    @Test
    void eventTypesWeDoNotHandleAreIgnoredWithoutBeingStored() {
        deliver("customer.created", "cus_1");

        assertThat(service.process("payload", "sig")).isEqualTo("IGNORED");
        verify(events, never()).save(any());
    }

    @Test
    void anAlreadyProcessedEventIsADuplicateAndCausesNoBusinessEffect() {
        deliver("invoice.paid", "in_1");
        when(events.findByEventId("evt_1")).thenReturn(Optional.of(StripeWebhookEventDocument.builder()
                .eventId("evt_1").status(StripeWebhookEventDocument.PROCESSED).build()));

        assertThat(service.process("payload", "sig")).isEqualTo("DUPLICATE");
        verify(billing, never()).retrieveInvoice(any());
        verify(fulfillment, never()).fulfill(any());
    }

    @Test
    void anEventStillBeingProcessedAsksStripeToRetryLater() {
        deliver("invoice.paid", "in_1");
        when(events.findByEventId("evt_1")).thenReturn(Optional.of(StripeWebhookEventDocument.builder()
                .eventId("evt_1").status(StripeWebhookEventDocument.PROCESSING).updatedAt(Instant.now()).build()));

        assertThatThrownBy(() -> service.process("payload", "sig")).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_ORDER_CONFLICT));
        verify(fulfillment, never()).fulfill(any());
    }

    @Test
    void aFailedEventIsMarkedFailedThenReprocessedOnRedelivery() {
        deliver("invoice.paid", "in_1");
        when(billing.retrieveInvoice("in_1")).thenReturn(invoice("in_1", "subscription_create", "paid", 99000));
        when(orderPersistence.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(
                order("order-1", 123, "STRIPE", PaymentOrderType.PRO_PERIOD, proSnapshot())));
        when(customerRefs.findByUserId("user-1")).thenReturn(Optional.of(
                StripeCustomerRefDocument.builder().userId("user-1").customerId("cus_1").build()));
        when(fulfillment.fulfill(any())).thenThrow(new IllegalStateException("db down")).thenReturn("FULFILLED");

        assertThatThrownBy(() -> service.process("payload", "sig")).isInstanceOf(IllegalStateException.class);
        StripeWebhookEventDocument failed = lastEvent();
        assertThat(failed.getStatus()).isEqualTo(StripeWebhookEventDocument.FAILED);
        assertThat(failed.getFailureReason()).isEqualTo("IllegalStateException");

        when(events.findByEventId("evt_1")).thenReturn(Optional.of(failed));
        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");
        assertThat(lastEvent().getStatus()).isEqualTo(StripeWebhookEventDocument.PROCESSED);
        verify(fulfillment, times(2)).fulfill(any());
    }

    // ---- 5.2 hoa don dau tien va gia han ----

    @Test
    void firstPaidInvoiceFulfillsTheOrderWithTheInvoicePeriodAndLinksTheCustomer() {
        deliver("invoice.paid", "in_1");
        when(billing.retrieveInvoice("in_1")).thenReturn(invoice("in_1", "subscription_create", "paid", 99000));
        when(orderPersistence.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(
                order("order-1", 123, "STRIPE", PaymentOrderType.PRO_PERIOD, proSnapshot())));
        when(customerRefs.findByUserId("user-1")).thenReturn(Optional.of(
                StripeCustomerRefDocument.builder().userId("user-1").customerId("cus_1").build()));
        when(fulfillment.fulfill(any())).thenReturn("FULFILLED");
        SubscriptionDocument doc = SubscriptionDocument.builder().id("sub-doc").userId("user-1").planType(PlanType.PRO)
                .status(SubscriptionStatus.ACTIVE).active(true).build();
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(doc));

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        ArgumentCaptor<PaymentGatewayPort.PaymentNotification> notification =
                ArgumentCaptor.forClass(PaymentGatewayPort.PaymentNotification.class);
        verify(fulfillment).fulfill(notification.capture());
        var n = notification.getValue();
        assertThat(n.orderCode()).isEqualTo(123);
        assertThat(n.amountVnd()).isEqualTo(99000);
        assertThat(n.currency()).isEqualTo("VND");
        assertThat(n.providerTransactionId()).isEqualTo("in_1");
        assertThat(n.provider()).isEqualTo("STRIPE");
        assertThat(n.periodStart()).isEqualTo(START);
        assertThat(n.periodEnd()).isEqualTo(END);
        assertThat(n.providerSubscriptionId()).isEqualTo("sub_1");
        assertThat(n.success()).isTrue();
        assertThat(doc.getProviderCustomerId()).isEqualTo("cus_1");
        assertThat(lastEvent().getStatus()).isEqualTo(StripeWebhookEventDocument.PROCESSED);
        assertThat(lastEvent().getFailureReason()).isEqualTo("FULFILLED");
    }

    @Test
    void invoiceForAnotherCustomerOrProviderIsNotFulfilled() {
        deliver("invoice.paid", "in_1");
        when(billing.retrieveInvoice("in_1")).thenReturn(invoice("in_1", "subscription_create", "paid", 99000));
        when(orderPersistence.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(
                order("order-1", 123, "STRIPE", PaymentOrderType.PRO_PERIOD, proSnapshot())));
        when(customerRefs.findByUserId("user-1")).thenReturn(Optional.of(
                StripeCustomerRefDocument.builder().userId("user-1").customerId("cus_OTHER").build()));

        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getStatus()).isEqualTo(StripeWebhookEventDocument.UNMATCHED);
        assertThat(lastEvent().getFailureReason()).isEqualTo("CUSTOMER_MISMATCH");
        verify(fulfillment, never()).fulfill(any());

        when(events.findByEventId("evt_1")).thenReturn(Optional.empty());
        when(orderPersistence.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(
                order("order-1", 123, "PAYOS", PaymentOrderType.PRO_PERIOD, proSnapshot())));
        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("ORDER_PROVIDER_MISMATCH");
        verify(fulfillment, never()).fulfill(any());
    }

    @Test
    void unpaidUnsupportedOrPeriodlessInvoicesAreNotFulfilled() {
        deliver("invoice.paid", "in_1");
        when(billing.retrieveInvoice("in_1")).thenReturn(invoice("in_1", "subscription_create", "open", 99000));
        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("INVOICE_NOT_PAID");

        when(billing.retrieveInvoice("in_1")).thenReturn(invoice("in_1", "manual", "paid", 130500));
        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("UNSUPPORTED_BILLING_REASON:manual");

        when(billing.retrieveInvoice("in_1")).thenReturn(new InvoiceSnapshot("in_1", "cus_1", "sub_1",
                "subscription_cycle", "paid", 99000, "vnd", START, null, null, Map.of()));
        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("INVOICE_WITHOUT_PERIOD");
        verify(fulfillment, never()).fulfill(any());
    }

    @Test
    void renewalCreatesOneNewOrderFromThePreviousSnapshotAtTheFullListPrice() {
        deliver("invoice.paid", "in_2");
        when(billing.retrieveInvoice("in_2")).thenReturn(invoice("in_2", "subscription_cycle", "paid", 180000));
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(
                Optional.of(subscriptionDoc(PlanType.PREMIUM, SubscriptionStatus.ACTIVE)));
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "in_2")).thenReturn(Optional.empty());
        when(periods.findTopBySubscriptionIdOrderByPeriodStartDesc("sub-doc")).thenReturn(Optional.of(
                EntitlementPeriodDocument.builder().periodId("upgrade-order").subscriptionId("sub-doc")
                        .sourceOrderId("upgrade-order").build()));
        // Order nang cap: da tra 130.500 nhung gia niem yet cua goi la 180.000 (khau tru 49.500).
        PaymentOrderSnapshot upgraded = new PaymentOrderSnapshot("PREMIUM_MONTHLY", "Premium", 130500, "VND",
                PlanType.PREMIUM, 1200, PeriodUnit.MONTH, 1, 100, 200, 180000, "period-pro", 49500, 49500);
        when(orderPersistence.findByIdAndUserId("upgrade-order", "user-1")).thenReturn(Optional.of(
                order("upgrade-order", 777, "STRIPE", PaymentOrderType.PLAN_UPGRADE, upgraded)));
        when(orderCodes.nextOrderCode()).thenReturn(999L);
        when(fulfillment.fulfill(any())).thenReturn("FULFILLED");

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        PaymentOrder renewal = saved.getValue();
        assertThat(renewal.orderCode()).isEqualTo(999);
        assertThat(renewal.requestKey()).isEqualTo("in_2");
        assertThat(renewal.provider()).isEqualTo("STRIPE");
        assertThat(renewal.orderType()).isEqualTo(PaymentOrderType.PRO_PERIOD);
        assertThat(renewal.status()).isEqualTo(PaymentOrderStatus.PENDING);
        assertThat(renewal.productSnapshot().amountVnd()).isEqualTo(180000);
        assertThat(renewal.productSnapshot().listPriceVnd()).isEqualTo(180000);
        assertThat(renewal.productSnapshot().carryInVnd()).isZero();
        assertThat(renewal.productSnapshot().sourcePeriodId()).isNull();
        assertThat(renewal.productSnapshot().planType()).isEqualTo(PlanType.PREMIUM);
        ArgumentCaptor<PaymentGatewayPort.PaymentNotification> notification =
                ArgumentCaptor.forClass(PaymentGatewayPort.PaymentNotification.class);
        verify(fulfillment).fulfill(notification.capture());
        assertThat(notification.getValue().orderCode()).isEqualTo(999);
        assertThat(notification.getValue().periodStart()).isEqualTo(START);
    }

    @Test
    void redeliveryOfARenewalInvoiceReusesTheOrderAndNeverCreatesASecondOne() {
        deliver("invoice.paid", "in_2");
        when(billing.retrieveInvoice("in_2")).thenReturn(invoice("in_2", "subscription_cycle", "paid", 99000));
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(
                Optional.of(subscriptionDoc(PlanType.PRO, SubscriptionStatus.ACTIVE)));
        PaymentOrder existing = order("renewal-order", 999, "STRIPE", PaymentOrderType.PRO_PERIOD, proSnapshot());
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "in_2")).thenReturn(Optional.of(existing));
        when(fulfillment.fulfill(any())).thenReturn("ALREADY_FULFILLED");

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        verify(orderPersistence, never()).save(any());
        verify(orderCodes, never()).nextOrderCode();
        assertThat(lastEvent().getFailureReason()).isEqualTo("ALREADY_FULFILLED");
    }

    @Test
    void renewalAmountIsForwardedUnchangedSoAMismatchEndsInReviewNotInAGrant() {
        deliver("invoice.paid", "in_2");
        when(billing.retrieveInvoice("in_2")).thenReturn(invoice("in_2", "subscription_cycle", "paid", 1000));
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(
                Optional.of(subscriptionDoc(PlanType.PRO, SubscriptionStatus.ACTIVE)));
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "in_2")).thenReturn(Optional.of(
                order("renewal-order", 999, "STRIPE", PaymentOrderType.PRO_PERIOD, proSnapshot())));
        when(fulfillment.fulfill(any())).thenReturn("REVIEW_REQUIRED");

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        ArgumentCaptor<PaymentGatewayPort.PaymentNotification> notification =
                ArgumentCaptor.forClass(PaymentGatewayPort.PaymentNotification.class);
        verify(fulfillment).fulfill(notification.capture());
        assertThat(notification.getValue().amountVnd()).isEqualTo(1000);
        assertThat(lastEvent().getFailureReason()).isEqualTo("REVIEW_REQUIRED");
        verify(subscriptions, never()).save(any());
    }

    @Test
    void renewalForAnUnknownSubscriptionIsAuditedAsUnmatched() {
        deliver("invoice.paid", "in_2");
        when(billing.retrieveInvoice("in_2")).thenReturn(invoice("in_2", "subscription_cycle", "paid", 99000));
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.empty());

        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getStatus()).isEqualTo(StripeWebhookEventDocument.UNMATCHED);
        assertThat(lastEvent().getFailureReason()).isEqualTo("SUBSCRIPTION_NOT_FOUND");
        verify(fulfillment, never()).fulfill(any());
    }

    // ---- 5.3 that bai thanh toan va dong bo trang thai ----

    @Test
    void failedRenewalMovesAnActiveSubscriptionToPastDueAndEmitsOneNotificationEvent() {
        deliver("invoice.payment_failed", "in_3");
        when(billing.retrieveInvoice("in_3")).thenReturn(invoice("in_3", "subscription_cycle", "open", 0));
        SubscriptionDocument doc = subscriptionDoc(PlanType.PRO, SubscriptionStatus.ACTIVE);
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(doc));
        when(outbox.findByEventId("stripe-invoice:in_3:payment_failed")).thenReturn(Optional.empty());

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        assertThat(doc.getStatus()).isEqualTo(SubscriptionStatus.PAST_DUE);
        ArgumentCaptor<PaymentOutboxDocument> outboxEvent = ArgumentCaptor.forClass(PaymentOutboxDocument.class);
        verify(outbox).save(outboxEvent.capture());
        assertThat(outboxEvent.getValue().getEventType()).isEqualTo("subscription.payment_failed");
        assertThat(outboxEvent.getValue().getPayload()).containsEntry("userId", "user-1")
                .containsEntry("invoiceId", "in_3").containsEntry("planType", "PRO");
        verify(fulfillment, never()).fulfill(any());
    }

    @Test
    void aFailureEventForAnInvoiceThatWasPaidOnRetryDoesNotDowngradeTheState() {
        deliver("invoice.payment_failed", "in_3");
        when(billing.retrieveInvoice("in_3")).thenReturn(invoice("in_3", "subscription_cycle", "paid", 99000));
        SubscriptionDocument doc = subscriptionDoc(PlanType.PRO, SubscriptionStatus.ACTIVE);
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(doc));

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        assertThat(doc.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        verify(subscriptions, never()).save(any());
        verify(outbox, never()).save(any());
    }

    @Test
    void failureWhileAlreadyPastDueOrCancelledChangesNothingAndEmitsNothing() {
        deliver("invoice.payment_failed", "in_3");
        when(billing.retrieveInvoice("in_3")).thenReturn(invoice("in_3", "subscription_cycle", "open", 0));
        SubscriptionDocument pastDue = subscriptionDoc(PlanType.PRO, SubscriptionStatus.PAST_DUE);
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(pastDue));
        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        when(events.findByEventId("evt_1")).thenReturn(Optional.empty());
        SubscriptionDocument cancelled = subscriptionDoc(PlanType.PRO, SubscriptionStatus.CANCELLED);
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(cancelled));
        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        assertThat(cancelled.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
        verify(outbox, never()).save(any());
    }

    @Test
    void failureOfTheFirstInvoiceOrAnUpgradeInvoiceIsNotAPastDueRenewal() {
        deliver("invoice.payment_failed", "in_3");
        when(billing.retrieveInvoice("in_3")).thenReturn(invoice("in_3", "subscription_create", "open", 0));

        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("UNSUPPORTED_BILLING_REASON:subscription_create");
        verify(subscriptions, never()).save(any());
    }

    private SubscriptionSnapshot remote(String status, boolean cancelAtPeriodEnd) {
        return new SubscriptionSnapshot("sub_1", "cus_1", status, cancelAtPeriodEnd, END, false, Map.of(), "si_1", "in_1");
    }

    @Test
    void subscriptionUpdatesSyncStatusAndTheCancelFlagButNeverThePlanOrPeriod() {
        record Case(String stripe, SubscriptionStatus expected) {}
        for (Case c : List.of(new Case("active", SubscriptionStatus.ACTIVE), new Case("trialing", SubscriptionStatus.ACTIVE),
                new Case("past_due", SubscriptionStatus.PAST_DUE), new Case("unpaid", SubscriptionStatus.PAST_DUE),
                new Case("incomplete", SubscriptionStatus.INCOMPLETE), new Case("canceled", SubscriptionStatus.CANCELLED),
                new Case("incomplete_expired", SubscriptionStatus.CANCELLED))) {
            deliver("customer.subscription.updated", "sub_1");
            when(events.findByEventId("evt_1")).thenReturn(Optional.empty());
            when(billing.retrieveSubscription("sub_1")).thenReturn(remote(c.stripe(), true));
            SubscriptionDocument doc = subscriptionDoc(PlanType.PRO, SubscriptionStatus.ACTIVE);
            when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(doc));

            assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

            verify(subscriptions).syncStripeSubscriptionStatus(eq(doc.getId()), eq("sub_1"),
                    eq(List.of(PlanType.PRO, PlanType.PREMIUM, PlanType.ENTERPRISE)),
                    eq(c.expected()), eq(true), any(Instant.class));
            verify(subscriptions, never()).save(any());
            clearInvocations(subscriptions);
        }
    }

    @Test
    void anOlderEventArrivingLateStillLeavesTheLatestStripeState() {
        // Su kien cu (past_due) den sau su kien moi (active): trang thai luon doc lai tu Stripe nen la active.
        when(billing.verifyWebhook("payload", "sig")).thenReturn(
                new BillingEvent("evt_new", "customer.subscription.updated", "sub_1"),
                new BillingEvent("evt_old", "customer.subscription.updated", "sub_1"));
        when(billing.retrieveSubscription("sub_1")).thenReturn(remote("active", false));
        SubscriptionDocument doc = subscriptionDoc(PlanType.PRO, SubscriptionStatus.PAST_DUE);
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(doc));

        service.process("payload", "sig");
        service.process("payload", "sig");

        verify(subscriptions, times(2)).syncStripeSubscriptionStatus(eq(doc.getId()), eq("sub_1"),
                eq(List.of(PlanType.PRO, PlanType.PREMIUM, PlanType.ENTERPRISE)),
                eq(SubscriptionStatus.ACTIVE), eq(false), any(Instant.class));
        verify(subscriptions, never()).save(any());
    }

    @Test
    void subscriptionEventsForExpiredOrUnknownSubscriptionsDoNotTouchTheAccount() {
        deliver("customer.subscription.deleted", "sub_1");
        when(billing.retrieveSubscription("sub_1")).thenReturn(remote("canceled", false));
        SubscriptionDocument expired = subscriptionDoc(PlanType.FREE, SubscriptionStatus.ACTIVE);
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(expired));
        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");
        assertThat(expired.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        verify(subscriptions, never()).save(any());

        when(events.findByEventId("evt_1")).thenReturn(Optional.empty());
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.empty());
        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("SUBSCRIPTION_NOT_FOUND");
    }

    @Test
    void checkoutCompletionNeverGrantsAnythingAndOnlyValidatesTheOrderLink() {
        deliver("checkout.session.completed", "cs_1");
        when(billing.retrieveCheckoutSession("cs_1")).thenReturn(new SubscriptionBillingPort.CheckoutSessionSnapshot(
                "cs_1", "cus_1", "sub_1", "order-1", "user-1", "complete"));
        when(orderPersistence.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(
                order("order-1", 123, "STRIPE", PaymentOrderType.PRO_PERIOD, proSnapshot())));

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("CHECKOUT_COMPLETED");
        verify(fulfillment, never()).fulfill(any());

        when(events.findByEventId("evt_1")).thenReturn(Optional.empty());
        when(billing.retrieveCheckoutSession("cs_1")).thenReturn(new SubscriptionBillingPort.CheckoutSessionSnapshot(
                "cs_1", "cus_1", "sub_1", "order-1", "user-1", "complete"));
        when(orderPersistence.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(
                new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PRO_PERIOD, proSnapshot(),
                        PaymentOrderStatus.PENDING, "STRIPE", "cs_OTHER", "url", null, null, null, null, "key-1", "fp",
                        Instant.now(), Instant.now(), 0L)));
        assertThat(service.process("payload", "sig")).isEqualTo("UNMATCHED");
        assertThat(lastEvent().getFailureReason()).isEqualTo("SESSION_ORDER_MISMATCH");
        verify(fulfillment, never()).fulfill(any());
    }
}
