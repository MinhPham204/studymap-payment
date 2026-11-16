package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentOrderReconciliationJobTest {
    @Mock PaymentOrderRepository orderRepository;
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock PaymentGatewayPort paymentGateway;
    @Mock PaymentFulfillmentService fulfillmentService;
    @Mock CreatePaymentOrderService createPaymentOrderService;
    private PaymentOrderReconciliationJob job;

    @BeforeEach
    void setUp() {
        job = new PaymentOrderReconciliationJob(orderRepository, orderPersistence, paymentGateway, fulfillmentService,
                createPaymentOrderService, org.mockito.Mockito.mock(StripeOrderReconciler.class));
        ReflectionTestUtils.setField(job, "minimumAgeSeconds", 30L);
        when(orderRepository.findTop100ByStatusInAndCreatedAtBeforeOrderByCreatedAtAsc(any(), any()))
                .thenReturn(List.of(order(PaymentOrderStatus.PENDING)));
    }

    @Test
    void paidLinkUsesSharedFulfillmentWithProviderTransactionAndPaidAmount() {
        when(paymentGateway.getPaymentLink(7001)).thenReturn(link("PAID", 99000, 99000, "tx-1", "link-1"));

        job.reconcileOnce();

        ArgumentCaptor<PaymentGatewayPort.PaymentNotification> captor =
                ArgumentCaptor.forClass(PaymentGatewayPort.PaymentNotification.class);
        verify(fulfillmentService).fulfill(captor.capture());
        assertThat(captor.getValue().orderCode()).isEqualTo(7001);
        assertThat(captor.getValue().amountVnd()).isEqualTo(99000);
        assertThat(captor.getValue().providerTransactionId()).isEqualTo("tx-1");
        assertThat(captor.getValue().paymentLinkId()).isEqualTo("link-1");
        assertThat(captor.getValue().currency()).isEqualTo("VND");
    }

    @Test
    void pendingLinkDoesNotFulfillAndCanceledLinkOnlyUpdatesInternalStatus() {
        when(paymentGateway.getPaymentLink(7001)).thenReturn(link("PENDING", 99000, 0, null, "link-1"));
        job.reconcileOnce();
        verifyNoInteractions(orderPersistence, fulfillmentService);

        when(paymentGateway.getPaymentLink(7001)).thenReturn(link("CANCELLED", 99000, 0, null, "link-1"));
        job.reconcileOnce();
        ArgumentCaptor<com.techmap.payment.domain.payment.PaymentOrder> orderCaptor =
                ArgumentCaptor.forClass(com.techmap.payment.domain.payment.PaymentOrder.class);
        verify(orderPersistence).save(orderCaptor.capture());
        assertThat(orderCaptor.getValue().status()).isEqualTo(PaymentOrderStatus.CANCELLED);
        verifyNoInteractions(fulfillmentService);
    }

    @Test
    void mismatchedPaymentLinkIsMarkedForReviewWithoutFulfillment() {
        when(paymentGateway.getPaymentLink(7001)).thenReturn(link("PAID", 99000, 99000, "tx-1", "other-link"));

        job.reconcileOnce();

        ArgumentCaptor<com.techmap.payment.domain.payment.PaymentOrder> captor =
                ArgumentCaptor.forClass(com.techmap.payment.domain.payment.PaymentOrder.class);
        verify(orderPersistence).save(captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(PaymentOrderStatus.REVIEW_REQUIRED);
        verifyNoInteractions(fulfillmentService);
    }

    @Test
    void paidAmountMismatchReachesFulfillmentValidationAndCannotGrantRights() {
        when(paymentGateway.getPaymentLink(7001)).thenReturn(link("PAID", 99000, 50000, "tx-1", "link-1"));

        job.reconcileOnce();

        verify(fulfillmentService).fulfill(argThat(notification -> notification.amountVnd() == 50000));
    }

    @Test
    void providerConfirmedCanceledUpgradeReleasesItsReservedValue() {
        PaymentOrderDocument canceledUpgrade = order(PaymentOrderStatus.PENDING);
        canceledUpgrade.setOrderType(PaymentOrderType.PLAN_UPGRADE);
        canceledUpgrade.setProductSnapshot(new PaymentOrderSnapshot("PREMIUM", "Premium", 150000, "VND",
                PlanType.PREMIUM, 1200, PeriodUnit.MONTH, 1, 100, 200,
                180000, "period-pro", 30000, 30000));
        when(orderRepository.findTop100ByStatusInAndCreatedAtBeforeOrderByCreatedAtAsc(any(), any()))
                .thenReturn(List.of(canceledUpgrade));
        when(paymentGateway.getPaymentLink(7001)).thenReturn(link("CANCELLED", 150000, 0, null, "link-1"));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        job.reconcileOnce();

        ArgumentCaptor<com.techmap.payment.domain.payment.PaymentOrder> captor =
                ArgumentCaptor.forClass(com.techmap.payment.domain.payment.PaymentOrder.class);
        verify(orderPersistence).save(captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(PaymentOrderStatus.CANCELLED);
        verify(createPaymentOrderService).releaseUpgradeReservation(captor.getValue());
        verifyNoInteractions(fulfillmentService);
    }

    @Test
    void providerTimeoutKeepsUpgradeHoldUntilStatusCanBeReconciled() {
        PaymentOrderDocument pendingUpgrade = order(PaymentOrderStatus.PENDING);
        pendingUpgrade.setOrderType(PaymentOrderType.PLAN_UPGRADE);
        pendingUpgrade.setProductSnapshot(new PaymentOrderSnapshot("PREMIUM", "Premium", 150000, "VND",
                PlanType.PREMIUM, 1200, PeriodUnit.MONTH, 1, 100, 200,
                180000, "period-pro", 30000, 30000));
        when(orderRepository.findTop100ByStatusInAndCreatedAtBeforeOrderByCreatedAtAsc(any(), any()))
                .thenReturn(List.of(pendingUpgrade));
        when(paymentGateway.getPaymentLink(7001)).thenThrow(new IllegalStateException("provider timeout"));

        job.reconcileOnce();

        verifyNoInteractions(orderPersistence, fulfillmentService, createPaymentOrderService);
    }

    private PaymentGatewayPort.PaymentLink link(String status, long amount, long paid,
                                                String reference, String paymentLinkId) {
        return new PaymentGatewayPort.PaymentLink(paymentLinkId, 7001, amount, paid, reference,
                Instant.parse("2026-11-04T11:00:00Z"), status, null);
    }

    private PaymentOrderDocument order(PaymentOrderStatus status) {
        return PaymentOrderDocument.builder().id("order-id").orderCode(7001L).userId("user-1")
                .orderType(PaymentOrderType.PRO_PERIOD)
                .productSnapshot(new PaymentOrderSnapshot("PRO", "PRO", 99000, "VND", PlanType.PRO,
                        500, PeriodUnit.MONTH, 1, 20))
                .status(status).provider("PAYOS").paymentLinkId("link-1").checkoutUrl("https://pay.test/link")
                .requestKey("req-1").requestFingerprint("fingerprint").createdAt(Instant.now().minusSeconds(300))
                .updatedAt(Instant.now()).version(0L).build();
    }
}
