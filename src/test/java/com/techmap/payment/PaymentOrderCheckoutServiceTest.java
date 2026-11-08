package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.CreatePaymentOrderService;
import com.techmap.payment.application.payment.service.PaymentOrderCheckoutService;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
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
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentOrderCheckoutServiceTest {
    @Mock CreatePaymentOrderService createOrderService;
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock PaymentGatewayPort paymentGateway;
    private PaymentOrderCheckoutService service;

    @BeforeEach
    void setUp() {
        service = new PaymentOrderCheckoutService(createOrderService, orderPersistence, paymentGateway);
    }

    @Test
    void returnsCheckoutLinkForTheServerPricedOrder() {
        PaymentOrder pending = order(null, PaymentOrderStatus.PENDING);
        when(createOrderService.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1"))
                .thenReturn(pending);
        when(paymentGateway.createPaymentLink(any())).thenReturn(
                new PaymentGatewayPort.PaymentLink("payos-link", 87654321, 99000,
                        0, null, null, "PENDING", "https://pay.payos.vn/link"));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        PaymentOrder result = service.createCheckout("user-1", PaymentOrderType.PRO_PERIOD,
                "PRO_MONTHLY", "key-1");

        assertThat(result.checkoutUrl()).isEqualTo("https://pay.payos.vn/link");
        assertThat(result.paymentLinkId()).isEqualTo("payos-link");
        assertThat(result.productSnapshot().amountVnd()).isEqualTo(99000L);
    }

    @Test
    void retriesUseExistingLinkAndOwnerLookupDoesNotLeakOtherOrders() {
        PaymentOrder alreadyLinked = order("https://pay.payos.vn/existing", PaymentOrderStatus.PENDING);
        when(createOrderService.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1"))
                .thenReturn(alreadyLinked);
        assertThat(service.createCheckout("user-1", PaymentOrderType.PRO_PERIOD,
                "PRO_MONTHLY", "key-1").checkoutUrl()).isEqualTo(alreadyLinked.checkoutUrl());
        verify(paymentGateway, never()).createPaymentLink(any());

        when(orderPersistence.findByIdAndUserId("order-1", "other-user")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getOwnedOrder("other-user", "order-1"))
                .isInstanceOf(AppException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_ORDER_NOT_FOUND);
    }

    @Test
    void orderCodeLookupRequiresMatchingOwner() {
        PaymentOrder owned = order("https://pay.payos.vn/existing", PaymentOrderStatus.FULFILLED);
        when(orderPersistence.findByOrderCode(87654321)).thenReturn(Optional.of(owned));

        assertThat(service.getOwnedOrderByOrderCode("user-1", 87654321)).isSameAs(owned);
        assertThatThrownBy(() -> service.getOwnedOrderByOrderCode("other-user", 87654321))
                .isInstanceOf(AppException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_ORDER_NOT_FOUND);
    }

    @Test
    void providerFailureDoesNotMarkOrderPaidAndReturnsRetryableError() {
        when(createOrderService.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-2"))
                .thenReturn(order(null, PaymentOrderStatus.PENDING));
        when(paymentGateway.createPaymentLink(any())).thenThrow(new RuntimeException("rate limited"));
        when(paymentGateway.getPaymentLink(87654321)).thenThrow(new RuntimeException("not found"));

        assertThatThrownBy(() -> service.createCheckout("user-1", PaymentOrderType.PRO_PERIOD,
                "PRO_MONTHLY", "key-2"))
                .isInstanceOf(AppException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_PROVIDER_ERROR);
        verify(orderPersistence).save(argThat(saved -> saved.status() == PaymentOrderStatus.EXPIRED));
    }

    @Test
    void payOsLinkFailureReleasesUpgradeHold() {
        PaymentOrder upgrade = new PaymentOrder("upgrade-1", 87654321, "user-1", PaymentOrderType.PLAN_UPGRADE,
                new PaymentOrderSnapshot("PREMIUM_MONTHLY", "Premium", 150000, "VND", PlanType.PREMIUM,
                        1200, PeriodUnit.MONTH, 1, 100, 200, 180000, "period-pro", 30000, 30000),
                PaymentOrderStatus.PENDING, "PAYOS", null, null, null, null, null, null,
                "key-upgrade", "PLAN_UPGRADE:PREMIUM_MONTHLY", Instant.now(), Instant.now(), 0L);
        when(createOrderService.create("user-1", PaymentOrderType.PLAN_UPGRADE, "PREMIUM_MONTHLY", "key-upgrade"))
                .thenReturn(upgrade);
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
        when(paymentGateway.createPaymentLink(any())).thenThrow(new RuntimeException("provider unavailable"));
        when(paymentGateway.getPaymentLink(87654321)).thenThrow(new RuntimeException("provider unavailable"));

        assertThatThrownBy(() -> service.createCheckout("user-1", PaymentOrderType.PLAN_UPGRADE,
                "PREMIUM_MONTHLY", "key-upgrade"))
                .isInstanceOf(AppException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_PROVIDER_ERROR);

        verify(createOrderService).releaseUpgradeReservation(argThat(saved ->
                saved.status() == PaymentOrderStatus.EXPIRED && saved.orderType() == PaymentOrderType.PLAN_UPGRADE));
    }

    @Test
    void ownerCanCancelOnlyPendingPayOSLink() {
        PaymentOrder linked = order("https://pay.payos.vn/existing", PaymentOrderStatus.PENDING);
        when(orderPersistence.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(linked));
        when(paymentGateway.cancelPaymentLink(87654321, "Cancelled by customer"))
                .thenReturn(new PaymentGatewayPort.PaymentLink("payos-link", 87654321,
                        99000, 0, null, null, "CANCELLED", linked.checkoutUrl()));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        PaymentOrder cancelled = service.cancelOwnedOrder("user-1", "order-1");

        assertThat(cancelled.status()).isEqualTo(PaymentOrderStatus.CANCELLED);
    }

    private PaymentOrder order(String checkoutUrl, PaymentOrderStatus status) {
        return new PaymentOrder("order-1", 87654321, "user-1", PaymentOrderType.PRO_PERIOD,
                new PaymentOrderSnapshot("PRO_MONTHLY", "Pro", 99000, "VND", PlanType.PRO,
                        500, PeriodUnit.MONTH, 1, 20), status, "PAYOS",
                checkoutUrl == null ? null : "payos-link", checkoutUrl, null, null, null,
                null, "key-1", "PRO_PERIOD:PRO_MONTHLY", Instant.now(), Instant.now(), 0L);
    }
}
