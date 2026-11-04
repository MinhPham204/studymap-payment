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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class CreatePaymentOrderServiceTest {
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock OrderCodeGeneratorPort orderCodeGenerator;
    @Mock PlanCatalogPort catalog;
    private CreatePaymentOrderService service;

    @BeforeEach
    void setUp() {
        service = new CreatePaymentOrderService(orderPersistence, orderCodeGenerator, catalog);
        lenient().when(catalog.getAllPlans()).thenReturn(List.of(
                new Plan("PRO_MONTHLY", "Pro", PlanType.PRO, 99000, PeriodUnit.MONTH,
                        1, 500, 20, 50, true, true)));
        lenient().when(catalog.findCreditPackageByCode("CREDIT_100"))
                .thenReturn(Optional.of(new CreditPackage("CREDIT_100", "100 credits", 5000, 100, true, true)));
        lenient().when(orderCodeGenerator.nextOrderCode()).thenReturn(12345L);
        lenient().doAnswer(invocation -> invocation.getArgument(0))
                .when(orderPersistence).save(any(PaymentOrder.class));
    }

    @Test
    void orderPriceAndBenefitsComeFromServerCatalogAndRetryReturnsSameOrder() {
        PaymentOrder saved = service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "attempt-1");
        when(orderPersistence.findByUserIdAndRequestKey("user-1", "attempt-1"))
                .thenReturn(Optional.of(saved));

        PaymentOrder retry = service.create("user-1", PaymentOrderType.PRO_PERIOD, "PRO_MONTHLY", "attempt-1");

        assertThat(saved.productSnapshot().amountVnd()).isEqualTo(99000);
        assertThat(saved.productSnapshot().creditAmount()).isEqualTo(500);
        assertThat(saved.orderCode()).isEqualTo(retry.orderCode());
        verify(orderPersistence).save(any(PaymentOrder.class));
        verify(orderCodeGenerator).nextOrderCode();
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
