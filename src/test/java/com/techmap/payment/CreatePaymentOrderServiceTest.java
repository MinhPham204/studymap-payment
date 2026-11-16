package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.OrderCodeGeneratorPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.CreatePaymentOrderService;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class CreatePaymentOrderServiceTest {
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock OrderCodeGeneratorPort orderCodeGenerator;
    @Mock PlanCatalogPort catalog;
    @Mock EntitlementPeriodRepository entitlementPeriods;
    @Mock com.techmap.payment.application.subscription.service.SubscriptionChannelGuard channelGuard;
    private CreatePaymentOrderService service;

    @BeforeEach
    void setUp() {
        service = new CreatePaymentOrderService(orderPersistence, orderCodeGenerator, catalog, entitlementPeriods, channelGuard);
        lenient().when(catalog.getAllPlans()).thenReturn(List.of(
                new Plan("PRO_MONTHLY", "Pro", PlanType.PRO, 99000, PeriodUnit.MONTH,
                        1, 500, 20, 50, true, true),
                new Plan("PREMIUM_MONTHLY", "Premium", PlanType.PREMIUM, 180000, PeriodUnit.MONTH,
                        1, 1200, 100, 200, true, true)));
        lenient().when(catalog.findCreditPackageByCode("CREDIT_100"))
                .thenReturn(Optional.of(new CreditPackage("CREDIT_100", "100 credits", 5000, 100, true, true)));
        lenient().when(orderCodeGenerator.nextOrderCode()).thenReturn(12345L);
        lenient().doAnswer(invocation -> invocation.getArgument(0))
                .when(orderPersistence).save(any(PaymentOrder.class));
    }

    @Test
    void upgradeReservesUnusedPaidResourcesAndSnapshotsCatalogAndCarryValue() {
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "upgrade-1")).thenReturn(Optional.empty());
        when(orderPersistence.findByUserIdAndStatusAndOrderType("user-1",
                com.techmap.payment.domain.payment.PaymentOrderStatus.PENDING, PaymentOrderType.PLAN_UPGRADE))
                .thenReturn(Optional.empty());
        EntitlementPeriodDocument current = EntitlementPeriodDocument.builder().periodId("period-pro")
                .userId("user-1").sourceOrderId("old-order").planCode("PRO_MONTHLY").planType(PlanType.PRO)
                .status("ACTIVE").priceVnd(99000).cashPaidVnd(99000).carryInVnd(0)
                .periodStart(java.time.Instant.now().minusSeconds(60)).periodEnd(java.time.Instant.now().plusSeconds(3600))
                .creditQuota(500).creditUsed(250).uploadQuotaBytes(20L * 1_073_741_824L)
                .uploadUsedBytes(10L * 1_073_741_824L).roadmapQuota(50).roadmapsCreated(25)
                .creditWeightPercent(50).uploadWeightPercent(30).roadmapWeightPercent(20)
                .creditUsed(250).creditReserved(0).uploadReservedBytes(0).roadmapsReserved(0).build();
        when(entitlementPeriods.findTopByUserIdAndStatusAndPlanTypeInAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
                eq("user-1"), eq("ACTIVE"), any(), any(), any()))
                .thenReturn(Optional.of(current));
        when(entitlementPeriods.save(any(EntitlementPeriodDocument.class))).thenAnswer(call -> call.getArgument(0));

        PaymentOrder order = service.create("user-1", PaymentOrderType.PLAN_UPGRADE,
                "PREMIUM_MONTHLY", "upgrade-1");

        assertThat(order.productSnapshot().listPriceVnd()).isEqualTo(180000);
        assertThat(order.productSnapshot().discountVnd()).isEqualTo(49500);
        assertThat(order.productSnapshot().carryInVnd()).isEqualTo(49500);
        assertThat(order.productSnapshot().amountVnd()).isEqualTo(130500);
        assertThat(order.productSnapshot().sourcePeriodId()).isEqualTo("period-pro");
        assertThat(current.getReservedUpgradeValueVnd()).isEqualTo(49500);
        assertThat(current.getReservedUpgradeOrderId()).isEqualTo("user-1:upgrade-1");
        assertThat(current.getCreditReserved()).isZero();
        assertThat(current.getRoadmapsReserved()).isZero();
    }

    @Test
    void aSecondUpgradeCheckoutCannotReserveTheSameActivePeriod() {
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "upgrade-2")).thenReturn(Optional.empty());
        when(orderPersistence.findByUserIdAndStatusAndOrderType("user-1",
                com.techmap.payment.domain.payment.PaymentOrderStatus.PENDING, PaymentOrderType.PLAN_UPGRADE))
                .thenReturn(Optional.empty());
        EntitlementPeriodDocument current = EntitlementPeriodDocument.builder().periodId("period-pro")
                .userId("user-1").sourceOrderId("old-order").planType(PlanType.PRO).status("ACTIVE")
                .priceVnd(99000).cashPaidVnd(99000).creditQuota(500).uploadQuotaBytes(1000).roadmapQuota(50)
                .creditWeightPercent(50).uploadWeightPercent(30).roadmapWeightPercent(20)
                .reservedUpgradeOrderId("user-1:upgrade-1").reservedUpgradeValueVnd(12000)
                .reservedUpgradeExpiresAt(java.time.Instant.now().plusSeconds(600)).build();
        when(entitlementPeriods.findTopByUserIdAndStatusAndPlanTypeInAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
                eq("user-1"), eq("ACTIVE"), any(), any(), any()))
                .thenReturn(Optional.of(current));

        assertThatThrownBy(() -> service.create("user-1", PaymentOrderType.PLAN_UPGRADE,
                "PREMIUM_MONTHLY", "upgrade-2"))
                .isInstanceOf(AppException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_ORDER_CONFLICT);

        verify(orderPersistence, never()).save(any(PaymentOrder.class));
        verify(entitlementPeriods, never()).save(any(EntitlementPeriodDocument.class));
    }

    @Test
    void failedOrderPersistenceReleasesTheUpgradeHold() {
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "upgrade-failure")).thenReturn(Optional.empty());
        when(orderPersistence.findByUserIdAndStatusAndOrderType("user-1",
                com.techmap.payment.domain.payment.PaymentOrderStatus.PENDING, PaymentOrderType.PLAN_UPGRADE))
                .thenReturn(Optional.empty());
        EntitlementPeriodDocument current = EntitlementPeriodDocument.builder().periodId("period-pro")
                .userId("user-1").sourceOrderId("old-order").planType(PlanType.PRO).status("ACTIVE")
                .priceVnd(99000).cashPaidVnd(99000).creditQuota(500).creditUsed(250)
                .uploadQuotaBytes(1000).uploadUsedBytes(500).roadmapQuota(50).roadmapsCreated(25)
                .creditWeightPercent(50).uploadWeightPercent(30).roadmapWeightPercent(20)
                .creditReserved(0).uploadReservedBytes(0).roadmapsReserved(0).build();
        when(entitlementPeriods.findTopByUserIdAndStatusAndPlanTypeInAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
                eq("user-1"), eq("ACTIVE"), any(), any(), any()))
                .thenReturn(Optional.of(current));
        when(entitlementPeriods.findByPeriodId("period-pro")).thenReturn(Optional.of(current));
        when(entitlementPeriods.save(any(EntitlementPeriodDocument.class))).thenAnswer(call -> call.getArgument(0));
        when(orderPersistence.save(any(PaymentOrder.class))).thenThrow(new IllegalStateException("database unavailable"));

        assertThatThrownBy(() -> service.create("user-1", PaymentOrderType.PLAN_UPGRADE,
                "PREMIUM_MONTHLY", "upgrade-failure"))
                .isInstanceOf(IllegalStateException.class);

        assertThat(current.getReservedUpgradeOrderId()).isNull();
        assertThat(current.getReservedUpgradeValueVnd()).isZero();
        assertThat(current.getReservedUpgradeExpiresAt()).isNull();
        verify(entitlementPeriods, times(2)).save(current);
    }

    @Test
    void orderPriceAndBenefitsComeFromServerCatalogAndRetryReturnsSameOrder() {
        PaymentOrder saved = service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "attempt-1");
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "attempt-1"))
                .thenReturn(Optional.of(saved));

        PaymentOrder retry = service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "attempt-1");

        assertThat(saved.productSnapshot().amountVnd()).isEqualTo(99000);
        assertThat(saved.productSnapshot().creditAmount()).isEqualTo(500);
        when(catalog.getAllPlans()).thenReturn(List.of(
                new Plan("PRO_MONTHLY", "Pro", PlanType.PRO, 120000, PeriodUnit.MONTH,
                        1, 700, 30, 80, true, true)));
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "attempt-2")).thenReturn(Optional.empty());
        PaymentOrder afterCatalogChange = service.create("user-1", PaymentOrderType.PRO_PERIOD,
                "PRO_MONTHLY", "attempt-2");
        assertThat(afterCatalogChange.productSnapshot().amountVnd()).isEqualTo(120000);
        assertThat(saved.productSnapshot().amountVnd()).isEqualTo(99000);
        assertThat(saved.productSnapshot().creditAmount()).isEqualTo(500);
        assertThat(saved.orderCode()).isEqualTo(retry.orderCode());
        verify(orderPersistence, times(2)).save(any(PaymentOrder.class));
        verify(orderCodeGenerator, times(2)).nextOrderCode();
    }

    @Test
    void topUpOrderSnapshotsCreditPackageAndReusedKeyForDifferentProductConflicts() {
        PaymentOrder saved = service.create("user-1", PaymentOrderType.CREDIT_TOP_UP, "CREDIT_100", "attempt-2");
        assertThat(saved.productSnapshot().amountVnd()).isEqualTo(5000);
        assertThat(saved.productSnapshot().creditAmount()).isEqualTo(100);

        when(orderPersistence.findByUserIdAndRequestKey("user-1", "attempt-2"))
                .thenReturn(Optional.of(saved));
        assertThatThrownBy(() -> service.create("user-1", PaymentOrderType.PRO_PERIOD,
                "PRO_MONTHLY", "attempt-2"))
                .isInstanceOf(AppException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
    }

    @Test
    void unknownOrHiddenProductDoesNotCreateOrder() {
        when(catalog.getAllPlans()).thenReturn(List.of());
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "attempt-3"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create("user-1", PaymentOrderType.PRO_PERIOD,
                "ENTERPRISE", "attempt-3"))
                .isInstanceOf(AppException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_PLAN);
        verify(orderPersistence, never()).save(any(PaymentOrder.class));
    }
}
