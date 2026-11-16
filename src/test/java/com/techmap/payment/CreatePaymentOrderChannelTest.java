package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.OrderCodeGeneratorPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.CreatePaymentOrderService;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.service.SubscriptionChannelGuard;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Kenh thanh toan trong tao order: PayOS bi chan khi co subscription the; Stripe co dau van tay rieng. */
@ExtendWith(MockitoExtension.class)
class CreatePaymentOrderChannelTest {
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock OrderCodeGeneratorPort orderCodeGenerator;
    @Mock PlanCatalogPort catalog;
    @Mock EntitlementPeriodRepository entitlementPeriods;
    @Mock SubscriptionChannelGuard channelGuard;
    private CreatePaymentOrderService service;

    @BeforeEach
    void setUp() {
        service = new CreatePaymentOrderService(orderPersistence, orderCodeGenerator, catalog, entitlementPeriods,
                channelGuard);
        lenient().when(catalog.getAllPlans()).thenReturn(List.of(
                new Plan("PRO_MONTHLY", "Pro", PlanType.PRO, 99000, PeriodUnit.MONTH, 1, 500, 20, 50, true, true)));
        lenient().when(catalog.findCreditPackageByCode("CREDIT_100"))
                .thenReturn(Optional.of(new CreditPackage("CREDIT_100", "100 credits", 5000, 100, true, true)));
        lenient().when(orderCodeGenerator.nextOrderCode()).thenReturn(12345L);
        lenient().when(orderPersistence.findByUserIdAndRequestKey(any(), any())).thenReturn(Optional.empty());
        lenient().when(orderPersistence.save(any(PaymentOrder.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void payosPlanPurchaseIsCheckedAgainstTheChannelGuard() {
        doThrow(new AppException(ErrorCode.BILLING_CHANNEL_CONFLICT)).when(channelGuard)
                .assertPayosPlanPurchaseAllowed(eq("user-1"), any());

        assertThatThrownBy(() -> service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BILLING_CHANNEL_CONFLICT));
        verify(orderPersistence, never()).save(any());
    }

    @Test
    void payosUpgradeIsCheckedAgainstTheChannelGuard() {
        doThrow(new AppException(ErrorCode.BILLING_CHANNEL_CONFLICT)).when(channelGuard)
                .assertPayosPlanPurchaseAllowed(eq("user-1"), any());

        assertThatThrownBy(() -> service.create("user-1", PaymentOrderType.PLAN_UPGRADE, "PRO_MONTHLY", "key-1"))
                .isInstanceOf(AppException.class);
        verify(orderPersistence, never()).save(any());
        verify(entitlementPeriods, never()).save(any());
    }

    @Test
    void creditTopUpIsNeverBlockedByACardSubscription() {
        PaymentOrder order = service.create("user-1", PaymentOrderType.CREDIT_TOP_UP, "CREDIT_100", "key-1");

        assertThat(order.provider()).isEqualTo("PAYOS");
        assertThat(order.orderType()).isEqualTo(PaymentOrderType.CREDIT_TOP_UP);
        verify(channelGuard, never()).assertPayosPlanPurchaseAllowed(any(), any());
    }

    @Test
    void stripeOrderSkipsThePayosGuardAndKeepsItsOwnProviderAndFingerprint() {
        PaymentOrder order = service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1", "STRIPE");

        assertThat(order.provider()).isEqualTo("STRIPE");
        assertThat(order.status()).isEqualTo(PaymentOrderStatus.PENDING);
        assertThat(order.requestFingerprint()).isEqualTo("PRO_PERIOD:PRO_MONTHLY:STRIPE");
        assertThat(order.productSnapshot().amountVnd()).isEqualTo(99000);
        verify(channelGuard, never()).assertPayosPlanPurchaseAllowed(any(), any());
    }

    @Test
    void payosOrderKeepsTheOriginalFingerprintFormat() {
        PaymentOrder order = service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1");

        assertThat(order.provider()).isEqualTo("PAYOS");
        assertThat(order.requestFingerprint()).isEqualTo("PRO_PERIOD:PRO_MONTHLY");
        verify(channelGuard).assertPayosPlanPurchaseAllowed(eq("user-1"), any());
    }

    @Test
    void replayOfAnExistingOrderDoesNotRunTheGuardAgain() {
        PaymentOrder existing = service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1", "STRIPE");
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "key-1")).thenReturn(Optional.of(existing));

        PaymentOrder replay = service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1", "STRIPE");

        assertThat(replay).isSameAs(existing);
    }

    @Test
    void sameRequestKeyCannotBeReusedAcrossChannels() {
        PaymentOrder stripeOrder = service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1", "STRIPE");
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "key-1")).thenReturn(Optional.of(stripeOrder));

        assertThatThrownBy(() -> service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "key-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_CONFLICT));
    }
}
