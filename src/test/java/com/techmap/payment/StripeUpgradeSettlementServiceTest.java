package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.CreatePaymentOrderService;
import com.techmap.payment.application.payment.service.StripeUpgradeSettlementService;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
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
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Dong mot lan nang cap that bai dung mot lan: void hoa don, xoa credit, giai phong giu cho. */
@ExtendWith(MockitoExtension.class)
class StripeUpgradeSettlementServiceTest {
    @Mock SubscriptionBillingPort billing;
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock CreatePaymentOrderService createOrderService;
    @Mock SubscriptionRepository subscriptions;
    private StripeUpgradeSettlementService service;
    private final AtomicReference<PaymentOrder> stored = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        service = new StripeUpgradeSettlementService(billing, orderPersistence, createOrderService, subscriptions);
        lenient().when(orderPersistence.findByIdAndUserId("order-1", "user-1"))
                .thenAnswer(call -> Optional.ofNullable(stored.get()));
        lenient().when(orderPersistence.save(any())).thenAnswer(call -> {
            stored.set(call.getArgument(0));
            return call.getArgument(0);
        });
        lenient().when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                SubscriptionDocument.builder().id("s1").userId("user-1").providerCustomerId("cus_1").build()));
    }

    private PaymentOrder order(PaymentOrderStatus status) {
        PaymentOrder order = new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PLAN_UPGRADE,
                new PaymentOrderSnapshot("PREMIUM_MONTHLY", "Premium", 130500, "VND", PlanType.PREMIUM, 1200,
                        PeriodUnit.MONTH, 1, 100, 200, 180000, "period-pro", 49500, 49500),
                status, "STRIPE", null, null, null, null, null, null, "key-1", "fp", Instant.now(), Instant.now(), 3L);
        stored.set(order);
        return order;
    }

    @Test
    void failureVoidsTheInvoiceRevertsTheCreditClosesTheOrderAndReleasesTheHoldInThatOrder() {
        PaymentOrder order = order(PaymentOrderStatus.PENDING);

        assertThat(service.failUpgrade(order, "STRIPE_UPGRADE_PAYMENT_FAILED", "in_9")).isTrue();

        InOrder steps = inOrder(billing, orderPersistence, createOrderService);
        steps.verify(billing).voidInvoice("in_9");
        steps.verify(billing).revertUpgradeCredit("cus_1", "order-1");
        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        steps.verify(orderPersistence).save(saved.capture());
        steps.verify(createOrderService).releaseUpgradeReservation(saved.getValue());
        assertThat(saved.getValue().status()).isEqualTo(PaymentOrderStatus.EXPIRED);
        assertThat(saved.getValue().reviewReason()).isEqualTo("STRIPE_UPGRADE_PAYMENT_FAILED");
        assertThat(saved.getValue().productSnapshot().carryInVnd()).isEqualTo(49500);
    }

    @Test
    void whenStripeAlreadyVoidedTheInvoiceNoVoidIsSentButTheCreditAndHoldAreStillCleared() {
        service.failUpgrade(order(PaymentOrderStatus.PENDING), "STRIPE_PENDING_UPDATE_EXPIRED", null);

        verify(billing, never()).voidInvoice(anyString());
        verify(billing).revertUpgradeCredit("cus_1", "order-1");
        verify(createOrderService).releaseUpgradeReservation(any());
    }

    @Test
    void closingTwiceRevertsAndReleasesExactlyOnce() {
        PaymentOrder order = order(PaymentOrderStatus.PENDING);

        assertThat(service.failUpgrade(order, "STRIPE_UPGRADE_PAYMENT_FAILED", "in_9")).isTrue();
        // Webhook invoice.payment_failed den sau khi yeu cau da tu don dep (hoac nguoc lai).
        assertThat(service.failUpgrade(order, "STRIPE_UPGRADE_PAYMENT_FAILED", "in_9")).isFalse();

        verify(billing, times(1)).voidInvoice("in_9");
        verify(billing, times(1)).revertUpgradeCredit("cus_1", "order-1");
        verify(orderPersistence, times(1)).save(any());
        verify(createOrderService, times(1)).releaseUpgradeReservation(any());
    }

    @Test
    void anOrderThatIsAlreadyFinishedIsNeverTouched() {
        for (PaymentOrderStatus status : new PaymentOrderStatus[]{PaymentOrderStatus.FULFILLED,
                PaymentOrderStatus.EXPIRED, PaymentOrderStatus.REVIEW_REQUIRED, PaymentOrderStatus.CANCELLED}) {
            assertThat(service.failUpgrade(order(status), "ANY", "in_9")).isFalse();
        }
        verify(billing, never()).voidInvoice(anyString());
        verify(billing, never()).revertUpgradeCredit(anyString(), anyString());
        verify(orderPersistence, never()).save(any());
        verify(createOrderService, never()).releaseUpgradeReservation(any());
    }

    @Test
    void ifTheInvoiceCannotBeVoidedBecauseItWasPaidTheOrderStaysPendingForTheInvoicePaidWebhook() {
        PaymentOrder order = order(PaymentOrderStatus.PENDING);
        doThrow(new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR)).when(billing).voidInvoice("in_9");

        assertThatThrownBy(() -> service.failUpgrade(order, "STRIPE_UPGRADE_PAYMENT_FAILED", "in_9"))
                .isInstanceOf(AppException.class);

        verify(billing, never()).revertUpgradeCredit(anyString(), anyString());
        verify(orderPersistence, never()).save(any());
        verify(createOrderService, never()).releaseUpgradeReservation(any());
        assertThat(stored.get().status()).isEqualTo(PaymentOrderStatus.PENDING);
    }

    @Test
    void withoutAKnownCustomerThereIsNoCreditToRevertButTheOrderIsStillClosed() {
        lenient().when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());

        assertThat(service.failUpgrade(order(PaymentOrderStatus.PENDING), "STRIPE_UPGRADE_REQUEST_FAILED", null)).isTrue();

        verify(billing, never()).revertUpgradeCredit(anyString(), anyString());
        verify(createOrderService).releaseUpgradeReservation(any());
    }
}
