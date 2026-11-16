package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.PaymentFulfillmentService;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionRepository;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.PlanUpgradeValueLedgerRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Hoi quy cho cac nhanh tu choi cua fulfill: khong cap quyen loi, chi danh dau kiem tra. */
@ExtendWith(MockitoExtension.class)
class PaymentFulfillmentRejectionTest {
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock PaymentRecordRepository paymentRepository;
    @Mock CreditGrantRepository grantRepository;
    @Mock CreditAccountRepository accountRepository;
    @Mock CreditTransactionRepository creditTransactionRepository;
    @Mock SubscriptionRepository subscriptionRepository;
    @Mock EntitlementPeriodRepository entitlementPeriodRepository;
    @Mock PlanUpgradeValueLedgerRepository upgradeLedgerRepository;
    @Mock RenewalReminderRepository renewalReminderRepository;
    @Mock PaymentOutboxRepository outboxRepository;
    private PaymentFulfillmentService service;
    private static final Instant PAID_AT = Instant.parse("2026-11-04T11:00:00Z");

    @BeforeEach
    void setUp() {
        service = new PaymentFulfillmentService(orderPersistence, paymentRepository, grantRepository,
                accountRepository, creditTransactionRepository, subscriptionRepository, entitlementPeriodRepository,
                upgradeLedgerRepository, renewalReminderRepository, outboxRepository);
    }

    @Test
    void unknownOrderThrowsNotFound() {
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.fulfill(notification(99000, "VND", "tx-1", "00", true)))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_ORDER_NOT_FOUND));
    }

    @Test
    void wrongAmountRequiresReviewAndGrantsNothing() {
        assertReviewOnly(notification(1000, "VND", "tx-1", "00", true), "PAYOS_FULFILLMENT_VALIDATION_MISMATCH");
    }

    @Test
    void wrongCurrencyRequiresReviewAndGrantsNothing() {
        assertReviewOnly(notification(99000, "USD", "tx-1", "00", true), "PAYOS_FULFILLMENT_VALIDATION_MISMATCH");
    }

    @Test
    void unsuccessfulNotificationRequiresReviewAndGrantsNothing() {
        assertReviewOnly(notification(99000, "VND", "tx-1", "00", false), "PAYOS_FULFILLMENT_VALIDATION_MISMATCH");
    }

    @Test
    void stripeNotificationRejectionUsesStripeReasonPrefix() {
        var stripe = new PaymentGatewayPort.PaymentNotification(123, 1000, "VND", "in_1", null, "paid", PAID_AT,
                true, "STRIPE", PAID_AT, PAID_AT.plusSeconds(86400), "sub_1");
        assertReviewOnly(stripe, "STRIPE_FULFILLMENT_VALIDATION_MISMATCH");
    }

    // Ma trang thai cua provider (PayOS "00") duoc gop vao success tai adapter; xem PayOSPaymentGatewayAdapterTest.

    @Test
    void missingTransactionReferenceRequiresReviewAndGrantsNothing() {
        assertReviewOnly(notification(99000, "VND", " ", "00", true), "PAYOS_TRANSACTION_REFERENCE_MISSING");
    }

    @Test
    void conflictingSecondPaymentForSameOrderRequiresReview() {
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(pendingOrder()));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
        when(paymentRepository.findByOrderId("order-1")).thenReturn(Optional.of(PaymentRecordDocument.builder()
                .orderId("order-1").providerTransactionId("tx-OTHER").amountVnd(99000).build()));

        assertThat(service.fulfill(notification(99000, "VND", "tx-1", "00", true))).isEqualTo("REVIEW_REQUIRED");

        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().reviewReason()).isEqualTo("MULTIPLE_OR_CONFLICTING_PAYMENTS");
        verify(grantRepository, never()).save(any());
        verify(subscriptionRepository, never()).save(any());
    }

    @Test
    void orderAlreadyInReviewIsReportedAsStateConflictWithoutChanges() {
        PaymentOrder review = copy(pendingOrder(), PaymentOrderStatus.REVIEW_REQUIRED);
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(review));

        assertThat(service.fulfill(notification(99000, "VND", "tx-1", "00", true))).isEqualTo("ORDER_STATE_CONFLICT");
        verify(orderPersistence, never()).save(any());
        verify(grantRepository, never()).save(any());
    }

    private void assertReviewOnly(PaymentGatewayPort.PaymentNotification notification, String reason) {
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(pendingOrder()));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        assertThat(service.fulfill(notification)).isEqualTo("REVIEW_REQUIRED");

        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().status()).isEqualTo(PaymentOrderStatus.REVIEW_REQUIRED);
        assertThat(saved.getValue().reviewReason()).isEqualTo(reason);
        verify(paymentRepository, never()).save(any());
        verify(grantRepository, never()).save(any());
        verify(accountRepository, never()).save(any());
        verify(subscriptionRepository, never()).save(any());
        verify(outboxRepository, never()).save(any());
    }

    private PaymentOrder pendingOrder() {
        return new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PRO_PERIOD,
                new PaymentOrderSnapshot("PRO_MONTHLY", "Pro", 99000, "VND", PlanType.PRO,
                        500, PeriodUnit.MONTH, 1, 20),
                PaymentOrderStatus.PENDING, "PAYOS", "link-1", "https://pay.payos.vn/link",
                null, null, null, null, "key-1", "test", Instant.now(), Instant.now(), 0L);
    }

    private static PaymentOrder copy(PaymentOrder o, PaymentOrderStatus status) {
        return new PaymentOrder(o.id(), o.orderCode(), o.userId(), o.orderType(), o.productSnapshot(), status,
                o.provider(), o.paymentLinkId(), o.checkoutUrl(), o.linkExpiresAt(), o.paidAt(), o.fulfilledAt(),
                o.reviewReason(), o.requestKey(), o.requestFingerprint(), o.createdAt(), o.updatedAt(), o.version());
    }

    private static PaymentGatewayPort.PaymentNotification notification(long amount, String currency,
                                                                       String tx, String status, boolean success) {
        return new PaymentGatewayPort.PaymentNotification(123, amount, currency, tx, "link-1", status, PAID_AT, success);
    }
}
