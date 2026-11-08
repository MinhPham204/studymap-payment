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
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.PlanUpgradeValueLedgerRepository;
import com.techmap.payment.infrastructure.subscription.persistence.PlanUpgradeValueLedgerDocument;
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
    @Mock EntitlementPeriodRepository entitlementPeriodRepository;
    @Mock PlanUpgradeValueLedgerRepository upgradeLedgerRepository;
    @Mock RenewalReminderRepository renewalReminderRepository;
    @Mock PaymentOutboxRepository outboxRepository;
    private PaymentFulfillmentService service;

    @BeforeEach
    void setUp() {
        service = new PaymentFulfillmentService(orderPersistence, paymentRepository, grantRepository,
                accountRepository, creditTransactionRepository, subscriptionRepository, entitlementPeriodRepository,
                upgradeLedgerRepository, renewalReminderRepository, outboxRepository);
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
        when(entitlementPeriodRepository.findBySourceOrderId("order-1")).thenReturn(Optional.empty());
        when(entitlementPeriodRepository.save(any())).thenAnswer(call -> call.getArgument(0));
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
        ArgumentCaptor<EntitlementPeriodDocument> period = ArgumentCaptor.forClass(EntitlementPeriodDocument.class);
        verify(entitlementPeriodRepository).save(period.capture());
        assertThat(period.getValue().getPeriodId()).isEqualTo("order-1");
        assertThat(period.getValue().getPriceVnd()).isEqualTo(99000);
        assertThat(period.getValue().getCreditWeightPercent()).isEqualTo(50);
        assertThat(period.getValue().getUploadWeightPercent()).isEqualTo(30);
        assertThat(period.getValue().getRoadmapWeightPercent()).isEqualTo(20);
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
    void upgradeClosesOldPeriodTransfersValueAndStartsFullNewPeriodOnce() {
        Instant paidAt = Instant.parse("2026-11-07T10:00:00Z");
        PaymentOrder upgrade = new PaymentOrder("upgrade-order", 123, "user-1", PaymentOrderType.PLAN_UPGRADE,
                new PaymentOrderSnapshot("PREMIUM_MONTHLY", "Premium", 130500, "VND", PlanType.PREMIUM,
                        1200, PeriodUnit.MONTH, 1, 100, 200, 180000, "period-pro", 49500, 49500),
                PaymentOrderStatus.PENDING, "PAYOS", "link-1", "https://pay.payos.vn/link", null, null, null,
                null, "key-1", "PLAN_UPGRADE:PREMIUM_MONTHLY", paidAt, paidAt, 0L);
        var notification = new PaymentGatewayPort.PaymentNotification(123, 130500, "VND", "tx-upgrade", "link-1",
                "00", paidAt, true);
        EntitlementPeriodDocument oldPeriod = EntitlementPeriodDocument.builder().id("old-period-doc")
                .periodId("period-pro").userId("user-1").sourceOrderId("old-order").status("ACTIVE")
                .priceVnd(99000).cashPaidVnd(99000).creditQuota(500).creditUsed(250)
                .uploadQuotaBytes(1000).uploadUsedBytes(500).roadmapQuota(50).roadmapsCreated(25)
                .reservedUpgradeOrderId("user-1:key-1").reservedUpgradeValueVnd(49500)
                .reservedUpgradeExpiresAt(paidAt.plusSeconds(600)).build();
        var currentSubscription = SubscriptionDocument.builder().id("subscription-1").userId("user-1")
                .planType(PlanType.PRO).status(com.techmap.payment.domain.subscription.SubscriptionStatus.ACTIVE)
                .currentPeriodStart(paidAt.minusSeconds(86400)).currentPeriodEnd(paidAt.plusSeconds(86400))
                .active(true).build();
        CreditGrantDocument oldGrant = CreditGrantDocument.builder().id("old-grant").userId("user-1")
                .source(CreditSource.PRO).grantKey("PRO:old-order").remainingAmount(200).originalAmount(500)
                .status(CreditGrantStatus.ACTIVE).build();
        CreditGrantDocument newGrant = CreditGrantDocument.builder().id("new-grant").userId("user-1")
                .source(CreditSource.PRO).grantKey("PRO:upgrade-order").remainingAmount(1200).originalAmount(1200)
                .startsAt(paidAt).expiresAt(paidAt.plusSeconds(30L * 86400)).status(CreditGrantStatus.ACTIVE).build();
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(upgrade));
        when(paymentRepository.findByOrderId("upgrade-order")).thenReturn(Optional.empty());
        when(paymentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(grantRepository.findByGrantKey("PRO:upgrade-order")).thenReturn(Optional.of(newGrant));
        when(grantRepository.findByGrantKey("PRO:old-order")).thenReturn(Optional.of(oldGrant));
        when(grantRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(accountRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                CreditAccountDocument.builder().id("account-1").userId("user-1").balance(300).active(true).build()));
        when(accountRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(creditTransactionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(currentSubscription));
        when(subscriptionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(entitlementPeriodRepository.findByPeriodId("period-pro")).thenReturn(Optional.of(oldPeriod));
        when(entitlementPeriodRepository.findBySourceOrderId("upgrade-order")).thenReturn(Optional.empty());
        when(entitlementPeriodRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(upgradeLedgerRepository.findByOrderId("upgrade-order")).thenReturn(Optional.empty());
        when(upgradeLedgerRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(outboxRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        assertThat(service.fulfill(notification)).isEqualTo("FULFILLED");

        assertThat(oldPeriod.getStatus()).isEqualTo("UPGRADED");
        assertThat(oldGrant.getRemainingAmount()).isZero();
        assertThat(oldGrant.getStatus()).isEqualTo(CreditGrantStatus.EXPIRED);
        assertThat(currentSubscription.getPlanType()).isEqualTo(PlanType.PREMIUM);
        assertThat(currentSubscription.getCurrentPeriodStart()).isEqualTo(paidAt);
        ArgumentCaptor<EntitlementPeriodDocument> period = ArgumentCaptor.forClass(EntitlementPeriodDocument.class);
        verify(entitlementPeriodRepository, org.mockito.Mockito.times(2)).save(period.capture());
        EntitlementPeriodDocument destination = period.getAllValues().stream()
                .filter(value -> "upgrade-order".equals(value.getPeriodId())).findFirst().orElseThrow();
        assertThat(destination.getPriceVnd()).isEqualTo(180000);
        assertThat(destination.getCashPaidVnd()).isEqualTo(130500);
        assertThat(destination.getCarryInVnd()).isEqualTo(49500);
        ArgumentCaptor<PlanUpgradeValueLedgerDocument> ledger = ArgumentCaptor.forClass(PlanUpgradeValueLedgerDocument.class);
        verify(upgradeLedgerRepository).save(ledger.capture());
        assertThat(ledger.getValue().getCarriedValueVnd()).isEqualTo(49500);
        assertThat(ledger.getValue().getCashPaidVnd()).isEqualTo(130500);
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
    void lateSuccessfulWebhookWithoutItsUpgradeHoldRequiresReviewAndGrantsNothing() {
        Instant paidAt = Instant.parse("2026-11-07T10:00:00Z");
        PaymentOrder expiredUpgrade = new PaymentOrder("upgrade-order", 123, "user-1", PaymentOrderType.PLAN_UPGRADE,
                new PaymentOrderSnapshot("PREMIUM_MONTHLY", "Premium", 130500, "VND", PlanType.PREMIUM,
                        1200, PeriodUnit.MONTH, 1, 100, 200, 180000, "period-pro", 49500, 49500),
                PaymentOrderStatus.EXPIRED, "PAYOS", "link-1", "https://pay.payos.vn/link", null, null, null,
                "PAYOS_LINK_EXPIRED", "key-1", "PLAN_UPGRADE:PREMIUM_MONTHLY", paidAt, paidAt, 1L);
        var notification = new PaymentGatewayPort.PaymentNotification(123, 130500, "VND", "tx-late", "link-1",
                "00", paidAt, true);
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(expiredUpgrade));
        when(entitlementPeriodRepository.findByPeriodId("period-pro")).thenReturn(Optional.of(
                EntitlementPeriodDocument.builder().periodId("period-pro").userId("user-1").status("ACTIVE")
                        .reservedUpgradeOrderId(null).build()));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));

        assertThat(service.fulfill(notification)).isEqualTo("REVIEW_REQUIRED");

        ArgumentCaptor<PaymentOrder> saved = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(orderPersistence).save(saved.capture());
        assertThat(saved.getValue().status()).isEqualTo(PaymentOrderStatus.REVIEW_REQUIRED);
        assertThat(saved.getValue().reviewReason()).isEqualTo("UPGRADE_RESERVATION_MISSING_OR_STALE");
        verify(paymentRepository, never()).save(any());
        verify(grantRepository, never()).save(any());
        verify(subscriptionRepository, never()).save(any());
        verify(outboxRepository, never()).save(any());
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
