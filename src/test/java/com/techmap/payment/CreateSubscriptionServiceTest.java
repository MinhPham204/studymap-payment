package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.CreatePaymentOrderService;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.service.CreateSubscriptionService;
import com.techmap.payment.application.subscription.service.SubscriptionChannelGuard;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CreateSubscriptionServiceTest {
    @Mock PlanCatalogPort catalog;
    @Mock SubscriptionChannelGuard guard;
    @Mock SubscriptionBillingPort billing;
    @Mock CreatePaymentOrderService createOrderService;
    @Mock PaymentOrderPersistencePort orderPersistence;
    private CreateSubscriptionService service;

    private static final Plan PRO = new Plan("PRO_MONTHLY", "Pro", PlanType.PRO, 99000, PeriodUnit.MONTH,
            1, 500, 20, 50, true, true);
    private static final Plan PREMIUM = new Plan("PREMIUM_MONTHLY", "Premium", PlanType.PREMIUM, 180000,
            PeriodUnit.MONTH, 1, 1200, 100, 200, true, true);

    @BeforeEach
    void setUp() {
        service = new CreateSubscriptionService(catalog, guard, billing, createOrderService, orderPersistence);
    }

    private void cardChannelReady() {
        when(billing.isAvailable()).thenReturn(true);
        when(catalog.getAllPlans()).thenReturn(List.of(PRO, PREMIUM));
    }

    private static PaymentOrder order(PaymentOrderStatus status, String checkoutUrl) {
        return new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PRO_PERIOD,
                new PaymentOrderSnapshot("PRO_MONTHLY", "Pro", 99000, "VND", PlanType.PRO, 500,
                        PeriodUnit.MONTH, 1, 20, 50),
                status, "STRIPE", checkoutUrl == null ? null : "cs_1", checkoutUrl, null, null, null, null,
                "key-1", "PRO_PERIOD:PRO_MONTHLY:STRIPE", Instant.now(), Instant.now(), 0L);
    }

    @Test
    void channelDisabledIsRejectedBeforeAnyOrNoOrderIsCreated() {
        when(billing.isAvailable()).thenReturn(false);

        assertThatThrownBy(() -> service.createSubscription("user-1", PlanType.PRO, BillingChannel.STRIPE, "key-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FEATURE_PENDING));
        verifyNoInteractions(createOrderService, orderPersistence, guard);
        verify(billing, never()).createSubscriptionCheckout(any());
    }

    @Test
    void payosChannelDoesNotUseTheSubscribeEndpoint() {
        assertThatThrownBy(() -> service.createSubscription("user-1", PlanType.PRO, BillingChannel.PAYOS, "key-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        verifyNoInteractions(createOrderService, billing);
    }

    @Test
    void freeOrUnknownPlanIsInvalid() {
        when(billing.isAvailable()).thenReturn(true);
        assertThatThrownBy(() -> service.createSubscription("user-1", PlanType.FREE, null, "key-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PLAN));
        when(catalog.getAllPlans()).thenReturn(List.of(PRO));
        assertThatThrownBy(() -> service.createSubscription("user-1", PlanType.PREMIUM, null, "key-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PLAN));
        verifyNoInteractions(createOrderService);
        verify(billing, never()).createSubscriptionCheckout(any());
    }

    @Test
    void channelConflictStopsBeforeCustomerOrOrderIsCreated() {
        cardChannelReady();
        doThrow(new AppException(ErrorCode.BILLING_CHANNEL_CONFLICT)).when(guard)
                .assertCardSubscriptionAllowed(eq("user-1"), any());

        assertThatThrownBy(() -> service.createSubscription("user-1", PlanType.PRO, null, "key-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BILLING_CHANNEL_CONFLICT));
        verify(billing, never()).ensureCustomer(anyString());
        verifyNoInteractions(createOrderService, orderPersistence);
    }

    @Test
    void successCreatesStripeOrderWithCatalogSnapshotAndReturnsCheckoutUrl() {
        cardChannelReady();
        when(billing.ensureCustomer("user-1")).thenReturn("cus_1");
        when(createOrderService.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1", "STRIPE"))
                .thenReturn(order(PaymentOrderStatus.PENDING, null));
        Instant expiry = Instant.now().plusSeconds(1800);
        when(billing.createSubscriptionCheckout(any()))
                .thenReturn(new SubscriptionBillingPort.HostedCheckout("cs_1", "https://checkout.stripe.test/c/cs_1", expiry));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        var response = service.createSubscription("user-1", PlanType.PRO, null, "key-1");

        assertThat(response.checkoutUrl()).isEqualTo("https://checkout.stripe.test/c/cs_1");
        assertThat(response.orderId()).isEqualTo("order-1");
        ArgumentCaptor<SubscriptionBillingPort.CheckoutCommand> command =
                ArgumentCaptor.forClass(SubscriptionBillingPort.CheckoutCommand.class);
        verify(billing).createSubscriptionCheckout(command.capture());
        assertThat(command.getValue().orderId()).isEqualTo("order-1");
        assertThat(command.getValue().orderCode()).isEqualTo(123);
        assertThat(command.getValue().customerId()).isEqualTo("cus_1");
        assertThat(command.getValue().planCode()).isEqualTo("PRO_MONTHLY");
        assertThat(command.getValue().amountVnd()).isEqualTo(99000);
        assertThat(command.getValue().periodUnit()).isEqualTo(PeriodUnit.MONTH);
        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().status()).isEqualTo(PaymentOrderStatus.PENDING);
        assertThat(saved.getValue().paymentLinkId()).isEqualTo("cs_1");
        assertThat(saved.getValue().checkoutUrl()).isEqualTo("https://checkout.stripe.test/c/cs_1");
        assertThat(saved.getValue().linkExpiresAt()).isEqualTo(expiry);
    }

    @Test
    void providerFailureLeavesNoPendingOrderAndRethrows() {
        cardChannelReady();
        when(billing.ensureCustomer("user-1")).thenReturn("cus_1");
        when(createOrderService.create(anyString(), any(), anyString(), anyString(), anyString()))
                .thenReturn(order(PaymentOrderStatus.PENDING, null));
        when(billing.createSubscriptionCheckout(any())).thenThrow(new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        assertThatThrownBy(() -> service.createSubscription("user-1", PlanType.PRO, null, "key-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_PROVIDER_ERROR));

        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().status()).isEqualTo(PaymentOrderStatus.EXPIRED);
        assertThat(saved.getValue().reviewReason()).isEqualTo("STRIPE_CHECKOUT_CREATION_FAILED");
        assertThat(saved.getValue().checkoutUrl()).isNull();
    }

    @Test
    void sameRequestKeyReturnsTheSameCheckoutWithoutOpeningAnotherSession() {
        cardChannelReady();
        when(billing.ensureCustomer("user-1")).thenReturn("cus_1");
        when(createOrderService.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1", "STRIPE"))
                .thenReturn(order(PaymentOrderStatus.PENDING, "https://checkout.stripe.test/c/cs_1"));

        var response = service.createSubscription("user-1", PlanType.PRO, BillingChannel.STRIPE, "key-1");

        assertThat(response.checkoutUrl()).isEqualTo("https://checkout.stripe.test/c/cs_1");
        assertThat(response.orderId()).isEqualTo("order-1");
        verify(billing, never()).createSubscriptionCheckout(any());
        verify(orderPersistence, never()).save(any());
    }

    @Test
    void anOrderThatIsNoLongerPendingCannotBeReplayed() {
        cardChannelReady();
        when(billing.ensureCustomer("user-1")).thenReturn("cus_1");
        when(createOrderService.create(anyString(), any(), anyString(), anyString(), anyString()))
                .thenReturn(order(PaymentOrderStatus.EXPIRED, null));

        assertThatThrownBy(() -> service.createSubscription("user-1", PlanType.PRO, null, "key-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_ORDER_CONFLICT));
        verify(billing, never()).createSubscriptionCheckout(any());
    }

    private void pendingCheckout(String planCode, Instant linkExpiresAt, String url) {
        PaymentOrder base = order(PaymentOrderStatus.PENDING, url);
        PaymentOrder pending = new PaymentOrder(base.id(), base.orderCode(), base.userId(), base.orderType(),
                new PaymentOrderSnapshot(planCode, planCode, 99000, "VND", PlanType.PRO, 500,
                        PeriodUnit.MONTH, 1, 20, 50),
                PaymentOrderStatus.PENDING, "STRIPE", base.paymentLinkId(), url, linkExpiresAt, null, null, null,
                "old-key", base.requestFingerprint(), Instant.now(), Instant.now(), 0L);
        when(orderPersistence.findLatestByUserIdAndStatusAndOrderTypeAndProvider("user-1",
                PaymentOrderStatus.PENDING, PaymentOrderType.PRO_PERIOD, "STRIPE")).thenReturn(java.util.Optional.of(pending));
    }

    @Test
    void livePendingCheckoutOfTheSamePlanIsReturnedInsteadOfOpeningASecondOne() {
        cardChannelReady();
        pendingCheckout("PRO_MONTHLY", Instant.now().plusSeconds(3600), "https://checkout.stripe.test/c/cs_old");

        var response = service.createSubscription("user-1", PlanType.PRO, BillingChannel.STRIPE, "new-key");

        assertThat(response.checkoutUrl()).isEqualTo("https://checkout.stripe.test/c/cs_old");
        verifyNoInteractions(createOrderService);
        verify(billing, never()).ensureCustomer(anyString());
        verify(billing, never()).createSubscriptionCheckout(any());
    }

    @Test
    void livePendingCheckoutOfAnotherPlanIsRejected() {
        cardChannelReady();
        pendingCheckout("PRO_MONTHLY", Instant.now().plusSeconds(3600), "https://checkout.stripe.test/c/cs_old");

        assertThatThrownBy(() -> service.createSubscription("user-1", PlanType.PREMIUM, BillingChannel.STRIPE, "new-key"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_ORDER_CONFLICT));
        verifyNoInteractions(createOrderService);
        verify(billing, never()).createSubscriptionCheckout(any());
    }

    @Test
    void expiredPendingCheckoutDoesNotBlockANewOne() {
        cardChannelReady();
        pendingCheckout("PRO_MONTHLY", Instant.now().minusSeconds(60), "https://checkout.stripe.test/c/cs_old");
        when(billing.ensureCustomer("user-1")).thenReturn("cus_1");
        when(createOrderService.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "new-key", "STRIPE"))
                .thenReturn(order(PaymentOrderStatus.PENDING, "https://checkout.stripe.test/c/cs_new"));

        var response = service.createSubscription("user-1", PlanType.PRO, BillingChannel.STRIPE, "new-key");

        assertThat(response.checkoutUrl()).isEqualTo("https://checkout.stripe.test/c/cs_new");
    }
}
