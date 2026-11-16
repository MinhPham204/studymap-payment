package com.techmap.payment;

import com.techmap.payment.application.payment.port.out.OrderCodeGeneratorPort;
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
import com.techmap.payment.infrastructure.stripe.StripeWebhookEventRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tim thay khi chay E2E: sau nang cap, ky cu va ky moi co the cung giay bat dau (Test Clock dong thoi gian), nen chon
 * ky theo thoi diem bat dau cho ra ky cu va gia han bi tinh theo gia goi cu (REVIEW_REQUIRED).
 */
@ExtendWith(MockitoExtension.class)
class StripeRenewalBaseOrderTest {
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

    private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");

    private static PaymentOrder order(String id, long amount, long list, PlanType plan) {
        return new PaymentOrder(id, 1, "user-1", PaymentOrderType.PRO_PERIOD,
                new PaymentOrderSnapshot("CODE", "Plan", amount, "VND", plan, 100, PeriodUnit.MONTH, 1, 1, 1, list,
                        null, 0, 0),
                PaymentOrderStatus.FULFILLED, "STRIPE", null, null, null, null, null, null, "k-" + id, "fp",
                Instant.now(), Instant.now(), 1L);
    }

    @Test
    void renewalIsPricedFromTheActivePeriodEvenWhenTheOldPeriodStartsAtTheSameSecond() {
        var service = new StripeWebhookService(billing, events, orderPersistence,
                new StripeInvoiceFulfiller(fulfillment, subscriptions), subscriptions, periods, orderCodes, outbox,
                customerRefs, upgrades);
        lenient().when(billing.isAvailable()).thenReturn(true);
        lenient().when(events.save(any())).thenAnswer(call -> call.getArgument(0));
        when(billing.verifyWebhook("payload", "sig")).thenReturn(new BillingEvent("evt_1", "invoice.paid", "in_5"));
        when(billing.retrieveInvoice("in_5")).thenReturn(new InvoiceSnapshot("in_5", "cus_1", "sub_1",
                "subscription_cycle", "paid", 180000, "vnd", START, START, START.plusSeconds(86400 * 30), Map.of()));
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(
                SubscriptionDocument.builder().id("sub-doc").userId("user-1").planType(PlanType.PREMIUM)
                        .status(SubscriptionStatus.ACTIVE).billingChannel(BillingChannel.STRIPE)
                        .providerSubscriptionId("sub_1").providerCustomerId("cus_1").active(true).build()));
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "in_5")).thenReturn(Optional.empty());
        // Hai ky cung periodStart: ky cu (PRO, UPGRADED) va ky moi (PREMIUM, ACTIVE).
        when(periods.findTopBySubscriptionIdAndStatusOrderByPeriodStartDesc("sub-doc", "ACTIVE")).thenReturn(Optional.of(
                EntitlementPeriodDocument.builder().periodId("upgrade-order").sourceOrderId("upgrade-order").build()));
        lenient().when(periods.findTopBySubscriptionIdOrderByPeriodStartDesc("sub-doc")).thenReturn(Optional.of(
                EntitlementPeriodDocument.builder().periodId("pro-order").sourceOrderId("pro-order").build()));
        when(orderPersistence.findByIdAndUserId("upgrade-order", "user-1")).thenReturn(Optional.of(
                order("upgrade-order", 81000, 180000, PlanType.PREMIUM)));
        lenient().when(orderPersistence.findByIdAndUserId("pro-order", "user-1")).thenReturn(Optional.of(
                order("pro-order", 99000, 99000, PlanType.PRO)));
        when(orderCodes.nextOrderCode()).thenReturn(999L);
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
        when(fulfillment.fulfill(any())).thenReturn("FULFILLED");

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().productSnapshot().amountVnd()).isEqualTo(180000);
        assertThat(saved.getValue().productSnapshot().planType()).isEqualTo(PlanType.PREMIUM);
    }

    @Test
    void withoutAnActivePeriodTheLatestOneIsUsed() {
        var service = new StripeWebhookService(billing, events, orderPersistence,
                new StripeInvoiceFulfiller(fulfillment, subscriptions), subscriptions, periods, orderCodes, outbox,
                customerRefs, upgrades);
        lenient().when(billing.isAvailable()).thenReturn(true);
        lenient().when(events.save(any())).thenAnswer(call -> call.getArgument(0));
        when(billing.verifyWebhook("payload", "sig")).thenReturn(new BillingEvent("evt_1", "invoice.paid", "in_5"));
        when(billing.retrieveInvoice("in_5")).thenReturn(new InvoiceSnapshot("in_5", "cus_1", "sub_1",
                "subscription_cycle", "paid", 99000, "vnd", START, START, START.plusSeconds(86400 * 30), Map.of()));
        when(subscriptions.findByProviderSubscriptionIdAndActiveTrue("sub_1")).thenReturn(Optional.of(
                SubscriptionDocument.builder().id("sub-doc").userId("user-1").planType(PlanType.FREE)
                        .status(SubscriptionStatus.ACTIVE).billingChannel(BillingChannel.STRIPE)
                        .providerSubscriptionId("sub_1").active(true).build()));
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "in_5")).thenReturn(Optional.empty());
        when(periods.findTopBySubscriptionIdAndStatusOrderByPeriodStartDesc("sub-doc", "ACTIVE")).thenReturn(Optional.empty());
        when(periods.findTopBySubscriptionIdOrderByPeriodStartDesc("sub-doc")).thenReturn(Optional.of(
                EntitlementPeriodDocument.builder().periodId("pro-order").sourceOrderId("pro-order").build()));
        when(orderPersistence.findByIdAndUserId("pro-order", "user-1")).thenReturn(Optional.of(
                order("pro-order", 99000, 99000, PlanType.PRO)));
        when(orderCodes.nextOrderCode()).thenReturn(999L);
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
        when(fulfillment.fulfill(any())).thenReturn("FULFILLED");

        assertThat(service.process("payload", "sig")).isEqualTo("PROCESSED");

        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().productSnapshot().amountVnd()).isEqualTo(99000);
    }
}
