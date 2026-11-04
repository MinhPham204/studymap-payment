package com.techmap.payment;

import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.PaymentFulfillmentService;
import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionRepository;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentFulfillmentServiceTest {
    @Mock PaymentOrderPersistencePort orderPersistence;
    @Mock PaymentRecordRepository paymentRepository;
    @Mock CreditGrantRepository grantRepository;
    @Mock CreditAccountRepository accountRepository;
    @Mock CreditTransactionRepository creditTransactionRepository;
    @Mock SubscriptionRepository subscriptionRepository;
    @Mock RenewalReminderRepository renewalReminderRepository;
    @Mock PaymentOutboxRepository outboxRepository;
    private PaymentFulfillmentService service;

    @BeforeEach
    void setUp() {
        service = new PaymentFulfillmentService(orderPersistence, paymentRepository, grantRepository,
                accountRepository, creditTransactionRepository, subscriptionRepository, renewalReminderRepository, outboxRepository);
        lenient().when(grantRepository.findByUserIdAndSourceAndStatusAndRemainingAmountGreaterThanAndStartsAtLessThanEqual(
                anyString(), any(), any(), anyLong(), any())).thenReturn(List.of());
    }

    @Test
    void proPaymentAtomicallyCreatesPaymentSubscriptionGrantLedgerAndOutbox() {
        PaymentOrder order = order(PaymentOrderType.PRO_PERIOD);
        PaymentGatewayPort.PaymentNotification notification = notification();
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderId("order-1")).thenReturn(Optional.empty());
        when(paymentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(grantRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(accountRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        when(accountRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(creditTransactionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        when(subscriptionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(outboxRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        // The grant is returned by persistence so the subscription uses the exact same period snapshot.
        CreditGrantDocument grant = CreditGrantDocument.builder().id("grant-1").userId("user-1")
                .source(CreditSource.PRO).originalAmount(500).remainingAmount(500)
                .startsAt(notification.paidAt()).expiresAt(notification.paidAt().plusSeconds(30L * 24 * 60 * 60))
                .grantKey("PRO:order-1").status(CreditGrantStatus.ACTIVE).build();
        when(grantRepository.save(any())).thenReturn(grant);
        when(grantRepository.findByGrantKey("PRO:order-1")).thenReturn(Optional.of(grant));

        assertThat(service.fulfill(notification)).isEqualTo("FULFILLED");

        ArgumentCaptor<PaymentOrder> savedOrder = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(savedOrder.capture());
        assertThat(savedOrder.getValue().status()).isEqualTo(PaymentOrderStatus.FULFILLED);
        ArgumentCaptor<CreditGrantDocument> savedGrant = ArgumentCaptor.forClass(CreditGrantDocument.class);
        verify(grantRepository).save(savedGrant.capture());
        assertThat(savedGrant.getValue().getSource()).isEqualTo(CreditSource.PRO);
        assertThat(savedGrant.getValue().getGrantKey()).isEqualTo("PRO:order-1");
        verify(paymentRepository).save(any(PaymentRecordDocument.class));
        verify(creditTransactionRepository).save(any(CreditTransactionDocument.class));
        verify(subscriptionRepository).save(any(SubscriptionDocument.class));
        verify(outboxRepository, org.mockito.Mockito.times(3)).save(any(PaymentOutboxDocument.class));
    }

    @Test
    void topUpPreservesNonExpiringPurchaseSourceAndDoesNotTouchSubscription() {
        PaymentOrder order = order(PaymentOrderType.CREDIT_TOP_UP);
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderId("order-1")).thenReturn(Optional.empty());
        when(paymentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(grantRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(accountRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        when(accountRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(creditTransactionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(outboxRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        assertThat(service.fulfill(notification())).isEqualTo("FULFILLED");
        ArgumentCaptor<CreditGrantDocument> savedGrant = ArgumentCaptor.forClass(CreditGrantDocument.class);
        verify(grantRepository).save(savedGrant.capture());
        assertThat(savedGrant.getValue().getSource()).isEqualTo(CreditSource.PURCHASE);
        assertThat(savedGrant.getValue().getExpiresAt()).isNull();
        verify(subscriptionRepository, never()).save(any());
        verify(outboxRepository, org.mockito.Mockito.times(2)).save(any(PaymentOutboxDocument.class));
    }

    @Test
    void lateDuplicateForAlreadyFulfilledOrderCreatesNoSecondBusinessEffect() {
        PaymentOrder fulfilled = new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PRO_PERIOD,
                new PaymentOrderSnapshot("PRO_MONTHLY", "Pro", 99000, "VND", PlanType.PRO,
                        500, PeriodUnit.MONTH, 1, 20), PaymentOrderStatus.FULFILLED, "PAYOS",
                "link-1", "https://pay.payos.vn/link", null, notification().paidAt(), Instant.now(),
                null, "key-1", "PRO_PERIOD:PRO_MONTHLY", Instant.now(), Instant.now(), 0L);
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(fulfilled));
        when(paymentRepository.findByOrderId("order-1")).thenReturn(Optional.of(PaymentRecordDocument.builder()
                .orderId("order-1").providerTransactionId("tx-1").amountVnd(99000).build()));

        assertThat(service.fulfill(notification())).isEqualTo("ALREADY_FULFILLED");
        verify(paymentRepository, never()).save(any());
        verify(grantRepository, never()).save(any());
        verify(subscriptionRepository, never()).save(any());
        verify(creditTransactionRepository, never()).save(any());
        verify(outboxRepository, never()).save(any());
        verify(orderPersistence, never()).save(any());
    }

    @Test
    void upgradingFromFreeExpiresOnlyFreeRemainderAndKeepsPurchaseGrantsUntouched() {
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(order(PaymentOrderType.PRO_PERIOD)));
        when(paymentRepository.findByOrderId("order-1")).thenReturn(Optional.empty());
        when(paymentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(grantRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(accountRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                CreditAccountDocument.builder().id("account-1").userId("user-1").balance(100)
                        .active(true).build()));
        when(accountRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(creditTransactionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        when(subscriptionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(outboxRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
        CreditGrantDocument proGrant = CreditGrantDocument.builder().id("pro-grant").userId("user-1")
                .source(CreditSource.PRO).originalAmount(500).remainingAmount(500)
                .startsAt(notification().paidAt()).expiresAt(notification().paidAt().plusSeconds(30L * 86400))
                .grantKey("PRO:order-1").status(CreditGrantStatus.ACTIVE).build();
        when(grantRepository.save(any())).thenReturn(proGrant);
        when(grantRepository.findByGrantKey("PRO:order-1")).thenReturn(Optional.of(proGrant));
        CreditGrantDocument freeGrant = CreditGrantDocument.builder().id("free-grant").userId("user-1")
                .source(CreditSource.FREE).grantKey("FREE:user-1:2026-11").remainingAmount(25)
                .originalAmount(50).startsAt(notification().paidAt().minusSeconds(86400))
                .expiresAt(notification().paidAt().plusSeconds(10L * 86400))
                .status(CreditGrantStatus.ACTIVE).build();
        when(grantRepository.findByUserIdAndSourceAndStatusAndRemainingAmountGreaterThanAndStartsAtLessThanEqual(
                "user-1", CreditSource.FREE, CreditGrantStatus.ACTIVE, 0, notification().paidAt()))
                .thenReturn(List.of(freeGrant));

        assertThat(service.fulfill(notification())).isEqualTo("FULFILLED");

        assertThat(freeGrant.getRemainingAmount()).isZero();
        assertThat(freeGrant.getStatus()).isEqualTo(CreditGrantStatus.EXPIRED);
        ArgumentCaptor<CreditTransactionDocument> ledger = ArgumentCaptor.forClass(CreditTransactionDocument.class);
        verify(creditTransactionRepository, org.mockito.Mockito.times(2)).save(ledger.capture());
        assertThat(ledger.getAllValues()).anySatisfy(entry -> {
            assertThat(entry.getType()).isEqualTo(com.techmap.payment.domain.credit.TransactionType.EXPIRATION);
            assertThat(entry.getSource()).isEqualTo(CreditSource.FREE);
            assertThat(entry.getAmount()).isEqualTo(25);
        });
        ArgumentCaptor<CreditAccountDocument> account = ArgumentCaptor.forClass(CreditAccountDocument.class);
        verify(accountRepository, org.mockito.Mockito.times(2)).save(account.capture());
        assertThat(account.getAllValues().getLast().getBalance()).isEqualTo(575);
    }

    @Test
    void proRenewalSchedulesNextGrantAfterCurrentPeriodWithoutAddingItToAvailableBalance() {
        Instant paidAt = notification().paidAt();
        Instant currentEnd = paidAt.plusSeconds(30L * 86400);
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(order(PaymentOrderType.PRO_PERIOD)));
        when(paymentRepository.findByOrderId("order-1")).thenReturn(Optional.empty());
        when(paymentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(grantRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(accountRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                CreditAccountDocument.builder().id("account-1").userId("user-1").balance(300)
                        .active(true).build()));
        when(accountRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(creditTransactionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                SubscriptionDocument.builder().id("subscription-1").userId("user-1").planType(PlanType.PRO)
                        .status(com.techmap.payment.domain.subscription.SubscriptionStatus.ACTIVE)
                        .currentPeriodStart(paidAt.minusSeconds(30L * 86400)).currentPeriodEnd(currentEnd)
                        .active(true).build()));
        when(subscriptionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(outboxRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
        CreditGrantDocument nextGrant = CreditGrantDocument.builder().id("next-grant").userId("user-1")
                .source(CreditSource.PRO).originalAmount(500).remainingAmount(500).startsAt(currentEnd)
                .expiresAt(currentEnd.plusSeconds(30L * 86400)).grantKey("PRO:order-1")
                .status(CreditGrantStatus.ACTIVE).build();
        when(grantRepository.save(any())).thenReturn(nextGrant);
        when(grantRepository.findByGrantKey("PRO:order-1")).thenReturn(Optional.of(nextGrant));

        assertThat(service.fulfill(notification())).isEqualTo("FULFILLED");

        assertThat(nextGrant.getStartsAt()).isEqualTo(currentEnd);
        ArgumentCaptor<CreditAccountDocument> account = ArgumentCaptor.forClass(CreditAccountDocument.class);
        verify(accountRepository).save(account.capture());
        assertThat(account.getValue().getBalance()).isEqualTo(300);
    }

    private PaymentOrder order(PaymentOrderType type) {
        boolean pro = type == PaymentOrderType.PRO_PERIOD;
        return new PaymentOrder("order-1", 123, "user-1", type,
                new PaymentOrderSnapshot(pro ? "PRO_MONTHLY" : "CREDIT_500", pro ? "Pro" : "500 Credits",
                        99000, "VND", pro ? PlanType.PRO : null, pro ? 500 : 500,
                        pro ? PeriodUnit.MONTH : null, pro ? 1 : 0, pro ? 20 : 0),
                PaymentOrderStatus.PENDING, "PAYOS", "link-1", "https://pay.payos.vn/link",
                null, null, null, null, "key-1", "test", Instant.now(), Instant.now(), 0L);
    }

    private PaymentGatewayPort.PaymentNotification notification() {
        return new PaymentGatewayPort.PaymentNotification(123, 99000, "VND", "tx-1", "link-1",
                "00", Instant.parse("2026-11-04T11:00:00Z"), true);
    }
}
