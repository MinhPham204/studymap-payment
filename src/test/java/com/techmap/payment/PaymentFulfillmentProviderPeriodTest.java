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
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionRepository;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.PlanUpgradeValueLedgerRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Fulfillment cho thanh toan dinh ky: ky, kenh va provider lay tu thong bao cua provider. */
@ExtendWith(MockitoExtension.class)
class PaymentFulfillmentProviderPeriodTest {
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

    private static final Instant PERIOD_START = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant PERIOD_END = Instant.parse("2027-01-01T00:00:00Z");

    @BeforeEach
    void setUp() {
        service = new PaymentFulfillmentService(orderPersistence, paymentRepository, grantRepository,
                accountRepository, creditTransactionRepository, subscriptionRepository, entitlementPeriodRepository,
                upgradeLedgerRepository, renewalReminderRepository, outboxRepository);
        lenient().when(grantRepository.findByUserIdAndSourceAndStatusAndRemainingAmountGreaterThanAndStartsAtLessThanEqual(
                anyString(), any(), any(), anyLong(), any())).thenReturn(List.of());
    }

    @Test
    void stripeRenewalUsesInvoicePeriodAndMarksCardChannel() {
        AtomicReference<CreditGrantDocument> savedGrant = stubCommon("STRIPE");
        SubscriptionDocument current = SubscriptionDocument.builder().id("sub-doc").userId("user-1")
                .planType(PlanType.PRO).status(SubscriptionStatus.ACTIVE)
                .billingChannel(BillingChannel.STRIPE)
                .currentPeriodStart(Instant.parse("2026-11-01T00:00:00Z")).currentPeriodEnd(PERIOD_START)
                .active(true).build();
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(current));
        when(subscriptionRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        var notification = new PaymentGatewayPort.PaymentNotification(123, 99000, "VND", "in_1", null, "paid",
                PERIOD_START.plusSeconds(60), true, "STRIPE", PERIOD_START, PERIOD_END, "sub_1");
        assertThat(service.fulfill(notification)).isEqualTo("FULFILLED");

        // Kỳ cấp quyền lợi đúng kỳ hóa đơn, không tính lại bằng addPlanPeriod.
        assertThat(savedGrant.get().getStartsAt()).isEqualTo(PERIOD_START);
        assertThat(savedGrant.get().getExpiresAt()).isEqualTo(PERIOD_END);
        assertThat(current.getCurrentPeriodStart()).isEqualTo(PERIOD_START);
        assertThat(current.getCurrentPeriodEnd()).isEqualTo(PERIOD_END);
        assertThat(current.getBillingChannel()).isEqualTo(BillingChannel.STRIPE);
        assertThat(current.getProviderSubscriptionId()).isEqualTo("sub_1");
        ArgumentCaptor<PaymentRecordDocument> payment = ArgumentCaptor.forClass(PaymentRecordDocument.class);
        verify(paymentRepository).save(payment.capture());
        assertThat(payment.getValue().getProvider()).isEqualTo("STRIPE");
        assertThat(payment.getValue().getProviderTransactionId()).isEqualTo("in_1");
    }

    @Test
    void payosOrderKeepsCalendarPeriodAndMarksPayosChannel() {
        AtomicReference<CreditGrantDocument> savedGrant = stubCommon("PAYOS");
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        ArgumentCaptor<SubscriptionDocument> subscription = ArgumentCaptor.forClass(SubscriptionDocument.class);
        when(subscriptionRepository.save(subscription.capture())).thenAnswer(call -> call.getArgument(0));

        Instant paidAt = Instant.parse("2026-11-04T11:00:00Z");
        var notification = new PaymentGatewayPort.PaymentNotification(123, 99000, "VND", "tx-1", "link-1", "00",
                paidAt, true);
        assertThat(service.fulfill(notification)).isEqualTo("FULFILLED");

        assertThat(notification.provider()).isEqualTo("PAYOS");
        assertThat(savedGrant.get().getStartsAt()).isEqualTo(paidAt);
        assertThat(savedGrant.get().getExpiresAt()).isEqualTo(Instant.parse("2026-12-04T11:00:00Z"));
        assertThat(subscription.getValue().getBillingChannel()).isEqualTo(BillingChannel.PAYOS);
        ArgumentCaptor<PaymentRecordDocument> payment = ArgumentCaptor.forClass(PaymentRecordDocument.class);
        verify(paymentRepository).save(payment.capture());
        assertThat(payment.getValue().getProvider()).isEqualTo("PAYOS");
    }

    @Test
    void invalidProviderPeriodFallsBackToPlanPeriod() {
        var invalid = new PaymentGatewayPort.PaymentNotification(123, 99000, "VND", "in_1", null, "paid",
                PERIOD_START, true, "STRIPE", PERIOD_END, PERIOD_START, "sub_1");
        assertThat(invalid.hasProviderPeriod()).isFalse();
        var missing = new PaymentGatewayPort.PaymentNotification(123, 99000, "VND", "in_1", null, "paid",
                PERIOD_START, true, "STRIPE", null, PERIOD_END, "sub_1");
        assertThat(missing.hasProviderPeriod()).isFalse();
    }

    /** Stub chung cho luong PRO_PERIOD; tra ve grant duoc luu de kiem tra. */
    private AtomicReference<CreditGrantDocument> stubCommon(String provider) {
        AtomicReference<CreditGrantDocument> savedGrant = new AtomicReference<>();
        PaymentOrder order = new PaymentOrder("order-1", 123, "user-1", PaymentOrderType.PRO_PERIOD,
                new PaymentOrderSnapshot("PRO_MONTHLY", "Pro", 99000, "VND", PlanType.PRO,
                        500, PeriodUnit.MONTH, 1, 20),
                PaymentOrderStatus.PENDING, provider, null, null, null, null, null, null,
                "key-1", "test", Instant.now(), Instant.now(), 0L);
        when(orderPersistence.findByOrderCode(123)).thenReturn(Optional.of(order));
        when(orderPersistence.save(any())).thenAnswer(call -> call.getArgument(0));
        when(paymentRepository.findByOrderId("order-1")).thenReturn(Optional.empty());
        when(paymentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(grantRepository.save(any())).thenAnswer(call -> {
            CreditGrantDocument grant = call.getArgument(0);
            grant.setStatus(CreditGrantStatus.ACTIVE);
            savedGrant.set(grant);
            return grant;
        });
        when(grantRepository.findByGrantKey("PRO:order-1")).thenAnswer(call -> Optional.ofNullable(savedGrant.get()));
        when(accountRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                CreditAccountDocument.builder().id("account-1").userId("user-1").balance(0).active(true).build()));
        when(accountRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(creditTransactionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(entitlementPeriodRepository.findBySourceOrderId("order-1")).thenReturn(Optional.empty());
        when(entitlementPeriodRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(outboxRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        return savedGrant;
    }
}
