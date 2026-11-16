package com.techmap.payment;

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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tim thay khi chay E2E tren sandbox: yeu cau nang cap that bai va webhook invoice.payment_failed cung dong mot
 * order, luong den sau gap OptimisticLockingFailureException va event bi danh dau FAILED.
 */
@ExtendWith(MockitoExtension.class)
class StripeUpgradeSettlementConcurrencyTest {
    @Mock SubscriptionBillingPort billing;
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock CreatePaymentOrderService createOrderService;
    @Mock SubscriptionRepository subscriptions;
    private StripeUpgradeSettlementService service;

    @BeforeEach
    void setUp() {
        service = new StripeUpgradeSettlementService(billing, orderPersistence, createOrderService, subscriptions);
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                SubscriptionDocument.builder().id("s1").userId("user-1").providerCustomerId("cus_1").build()));
    }

    private static PaymentOrder order(PaymentOrderStatus status, long version) {
        return new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PLAN_UPGRADE,
                new PaymentOrderSnapshot("PREMIUM", "Premium", 81000, "VND", PlanType.PREMIUM, 1200, PeriodUnit.MONTH, 1,
                        100, 200, 180000, "period-pro", 99000, 99000),
                status, "STRIPE", null, null, null, null, null, null, "key-1", "fp", Instant.now(), Instant.now(), version);
    }

    @Test
    void theLoserOfAConcurrentCloseReportsAlreadyClosedAndDoesNotReleaseTwice() {
        when(orderPersistence.findByIdAndUserId("order-1", "user-1"))
                .thenReturn(Optional.of(order(PaymentOrderStatus.PENDING, 1)))   // doc truoc khi luu
                .thenReturn(Optional.of(order(PaymentOrderStatus.EXPIRED, 2)));  // luong kia da dong xong
        when(orderPersistence.save(any())).thenThrow(new OptimisticLockingFailureException("version conflict"));

        assertThat(service.failUpgrade(order(PaymentOrderStatus.PENDING, 1), "STRIPE_UPGRADE_PAYMENT_FAILED", "in_9"))
                .isFalse();

        verify(createOrderService, never()).releaseUpgradeReservation(any());
        // Cac buoc ben ngoai deu idempotent nen viec chay hai lan khong gay hai.
        verify(billing).voidInvoice("in_9");
        verify(billing).revertUpgradeCredit("cus_1", "order-1");
    }

    @Test
    void aVersionConflictThatLeavesTheOrderPendingIsNotSwallowed() {
        when(orderPersistence.findByIdAndUserId("order-1", "user-1"))
                .thenReturn(Optional.of(order(PaymentOrderStatus.PENDING, 1)))
                .thenReturn(Optional.of(order(PaymentOrderStatus.PENDING, 2)));
        when(orderPersistence.save(any())).thenThrow(new OptimisticLockingFailureException("version conflict"));

        assertThatThrownBy(() -> service.failUpgrade(order(PaymentOrderStatus.PENDING, 1), "ANY", null))
                .isInstanceOf(OptimisticLockingFailureException.class);

        verify(createOrderService, never()).releaseUpgradeReservation(any());
    }
}
