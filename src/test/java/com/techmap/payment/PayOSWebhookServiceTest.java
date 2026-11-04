package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.PayOSWebhookService;
import com.techmap.payment.application.payment.service.PaymentFulfillmentService;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.payment.persistence.ProcessedPaymentCallbackPersistenceAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class PayOSWebhookServiceTest {
    @Mock PaymentGatewayPort paymentGateway;
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock ProcessedPaymentCallbackPersistenceAdapter callbackPersistence;
    @Mock PaymentFulfillmentService fulfillmentService;
    private PayOSWebhookService service;
    private final PaymentGatewayPort.PaymentWebhookPayload payload = new PaymentGatewayPort.PaymentWebhookPayload(
            "00", "success", true, new PaymentGatewayPort.PaymentWebhookData(123, 99000,
            "MM123", "123456", "tx-1", "2026-11-04 18:00:00", "VND", "link-1", "00",
            "Success", "", "", "", "", "", ""), "signature");

    @BeforeEach
    void setUp() {
        service = new PayOSWebhookService(paymentGateway, orderPersistence, callbackPersistence, fulfillmentService);
        lenient().when(callbackPersistence.existsByCallbackIdentity(anyString())).thenReturn(false);
    }

    @Test
    void verifiesAndMatchesOrderBeforeMarkingItPaid() {
        PaymentGatewayPort.PaymentNotification notification = notification(99000, "VND", "00", true);
        when(paymentGateway.verifyWebhook(payload)).thenReturn(notification);
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(order(PaymentOrderStatus.PENDING)));
        when(fulfillmentService.fulfill(notification)).thenReturn("FULFILLED");

        assertThat(service.process(payload)).isEqualTo("FULFILLED");
        verify(fulfillmentService).fulfill(notification);
        verify(callbackPersistence).record(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(123L),
                org.mockito.ArgumentMatchers.eq("FULFILLED"));
    }

    @Test
    void invalidSignatureDoesNotReadOrderOrRecordCallback() {
        when(paymentGateway.verifyWebhook(payload)).thenThrow(new IllegalArgumentException("invalid signature"));

        assertThatThrownBy(() -> service.process(payload)).isInstanceOf(AppException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_SIGNATURE_INVALID);
        verify(orderPersistence, never()).findByOrderCode(123);
        verify(callbackPersistence, never()).record(anyString(), anyString(), any(), anyString());
    }

    @Test
    void unknownOrderAndAmountMismatchAreAuditedWithoutMarkingPaid() {
        when(paymentGateway.verifyWebhook(payload)).thenReturn(notification(99000, "VND", "00", true));
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.empty());
        assertThat(service.process(payload)).isEqualTo("UNKNOWN_ORDER");

        when(callbackPersistence.existsByCallbackIdentity(anyString())).thenReturn(false);
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(order(PaymentOrderStatus.PENDING)));
        when(paymentGateway.verifyWebhook(payload)).thenReturn(notification(1000, "VND", "00", true));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
        assertThat(service.process(payload)).isEqualTo("REVIEW_REQUIRED");
        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().status()).isEqualTo(PaymentOrderStatus.REVIEW_REQUIRED);
        verify(callbackPersistence).record(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(123L),
                org.mockito.ArgumentMatchers.eq("UNKNOWN_ORDER"));
        verify(callbackPersistence).record(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(123L),
                org.mockito.ArgumentMatchers.eq("REVIEW_REQUIRED"));
    }

    @Test
    void duplicateCallbackIsAcknowledgedWithoutLoadingOrder() {
        when(callbackPersistence.existsByCallbackIdentity(anyString())).thenReturn(true);
        when(paymentGateway.verifyWebhook(payload)).thenReturn(notification(99000, "VND", "00", true));

        assertThat(service.process(payload)).isEqualTo("DUPLICATE");
        verify(orderPersistence, never()).findByOrderCode(123);
    }

    private PaymentGatewayPort.PaymentNotification notification(long amount, String currency,
                                                                 String status, boolean success) {
        return new PaymentGatewayPort.PaymentNotification(123, amount, currency, "tx-1",
                "link-1", status, Instant.parse("2026-11-04T11:00:00Z"), success);
    }

    private PaymentOrder order(PaymentOrderStatus status) {
        return new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PRO_PERIOD,
                new PaymentOrderSnapshot("PRO_MONTHLY", "Pro", 99000, "VND", PlanType.PRO,
                        500, PeriodUnit.MONTH, 1, 20), status, "PAYOS", "link-1",
                "https://pay.payos.vn/link", Instant.now(), null, null, null,
                "key-1", "PRO_PERIOD:PRO_MONTHLY", Instant.now(), Instant.now(), 0L);
    }
}
