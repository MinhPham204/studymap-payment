package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.application.credit.service.CreditGrantDebitWorker;
import com.techmap.payment.application.credit.service.MonthlyFreeCreditService;
import com.techmap.payment.domain.credit.*;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.credit.persistence.*;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreditGrantDebitWorkerTest {
    @Mock CreditGrantRepository grantRepository;
    @Mock CreditTransactionAllocationRepository allocationRepository;
    @Mock SubscriptionRepository subscriptionRepository;
    @Mock EntitlementPeriodRepository entitlementPeriodRepository;
    @Mock CreditAccountPersistencePort accountPort;
    @Mock CreditTransactionPersistencePort transactionPort;
    @Mock PaymentOutboxRepository outboxRepository;
    @Mock MonthlyFreeCreditService monthlyFreeCreditService;
    private CreditGrantDebitWorker worker;

    @BeforeEach
    void setup() {
        worker = new CreditGrantDebitWorker(grantRepository, allocationRepository, subscriptionRepository,
                entitlementPeriodRepository, accountPort, transactionPort, outboxRepository, monthlyFreeCreditService);
        lenient().when(accountPort.findOrCreateByUserId("user-1")).thenReturn(
                new CreditAccount("account-1", "user-1", 0, 100, 0, true, null, null, null));
        lenient().when(accountPort.updateBalanceProjection(eq("user-1"), anyLong(), anyLong()))
                .thenAnswer(call -> new CreditAccount("account-1", "user-1", call.getArgument(1),
                        100, call.getArgument(2), true, null, null, null));
        lenient().when(transactionPort.save(any())).thenReturn(new CreditTransaction("tx-1", "account-1",
                TransactionType.USAGE, -100, FeatureType.AI_GENERATION, "generate", "ref-1",
                true, Instant.now(), null, null));
    }

    @Test
    void spendsCurrentProGrantBeforePurchaseAndPersistsSplitAllocation() {
        proSubscription();
        CreditGrantDocument pro = grant("pro-1", CreditSource.PRO, 60, Instant.now().plusSeconds(3600));
        CreditGrantDocument purchase = grant("purchase-1", CreditSource.PURCHASE, 50, null);
        stubAvailable(CreditSource.PRO, List.of(pro));
        stubAvailable(CreditSource.PURCHASE, List.of(purchase));

        var result = worker.debit(command(100), "fingerprint-1");

        assertThat(result.newBalance()).isEqualTo(10);
        assertThat(pro.getRemainingAmount()).isZero();
        assertThat(pro.getStatus()).isEqualTo(CreditGrantStatus.DEPLETED);
        assertThat(purchase.getRemainingAmount()).isEqualTo(10);
        ArgumentCaptor<List<CreditTransactionAllocationDocument>> allocations = ArgumentCaptor.forClass(List.class);
        verify(allocationRepository).saveAll(allocations.capture());
        assertThat(allocations.getValue()).extracting(CreditTransactionAllocationDocument::getAmount)
                .containsExactly(60L, 40L);
        assertThat(allocations.getValue()).extracting(CreditTransactionAllocationDocument::getSource)
                .containsExactly(CreditSource.PRO, CreditSource.PURCHASE);
        verify(accountPort).updateBalanceProjection("user-1", 10, 100);
        verify(outboxRepository).save(argThat(event -> event.getEventId().equals("credit-usage:ref-1")
                && event.getStatus().equals("PENDING")
                && event.getPayload().get("eventId").equals("credit-usage:ref-1")));
    }

    @Test
    void insufficientCreditDoesNotMutateAnyGrantOrLedger() {
        proSubscription();
        CreditGrantDocument pro = grant("pro-1", CreditSource.PRO, 20, Instant.now().plusSeconds(3600));
        stubAvailable(CreditSource.PRO, List.of(pro));
        stubAvailable(CreditSource.PURCHASE, List.of());

        assertThatThrownBy(() -> worker.debit(command(21), "fingerprint-1")).isInstanceOf(AppException.class)
                .satisfies(error -> assertThat(((AppException) error).getErrorCode())
                        .isEqualTo(ErrorCode.INSUFFICIENT_CREDITS));
        verify(grantRepository, never()).save(any());
        verifyNoInteractions(transactionPort, allocationRepository, outboxRepository);
        verify(accountPort, never()).updateBalanceProjection(anyString(), anyLong(), anyLong());
    }

    @Test
    void freeEntitlementIsChosenWhenNoEffectiveProPeriodExists() {
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                SubscriptionDocument.builder().planType(PlanType.PRO).status(SubscriptionStatus.ACTIVE)
                        .currentPeriodStart(Instant.now().minusSeconds(3600))
                        .currentPeriodEnd(Instant.now().minusSeconds(1)).active(true).build()));
        CreditGrantDocument free = grant("free-1", CreditSource.FREE, 30, Instant.now().plusSeconds(3600));
        stubAvailable(CreditSource.FREE, List.of(free));
        stubAvailable(CreditSource.PURCHASE, List.of());

        assertThat(worker.debit(command(10), "fingerprint-1").newBalance()).isEqualTo(20);
        verify(grantRepository).findByUserIdAndSourceAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtAfterOrderByExpiresAtAsc(
                eq("user-1"), eq(CreditSource.FREE), eq(CreditGrantStatus.ACTIVE), any(), eq(0L), any());
    }

    private void proSubscription() {
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                SubscriptionDocument.builder().planType(PlanType.PRO).status(SubscriptionStatus.ACTIVE)
                        .currentPeriodStart(Instant.now().minusSeconds(3600))
                        .currentPeriodEnd(Instant.now().plusSeconds(3600)).active(true).build()));
    }

    private void stubAvailable(CreditSource source, List<CreditGrantDocument> grants) {
        when(grantRepository.findByUserIdAndSourceAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtAfterOrderByExpiresAtAsc(
                eq("user-1"), eq(source), eq(CreditGrantStatus.ACTIVE), any(), eq(0L), any())).thenReturn(grants);
        when(grantRepository.findByUserIdAndSourceAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtIsNull(
                eq("user-1"), eq(source), eq(CreditGrantStatus.ACTIVE), any(), eq(0L))).thenReturn(List.of());
    }

    private CreditGrantDocument grant(String id, CreditSource source, long remaining, Instant expiry) {
        return CreditGrantDocument.builder().id(id).userId("user-1").source(source).originalAmount(remaining)
                .remainingAmount(remaining).startsAt(Instant.now().minusSeconds(60)).expiresAt(expiry)
                .grantKey(source + ":" + id).status(CreditGrantStatus.ACTIVE).version(0L).build();
    }

    private ConsumeCreditsUseCase.ConsumeCommand command(long amount) {
        return new ConsumeCreditsUseCase.ConsumeCommand("user-1", FeatureType.AI_GENERATION,
                amount, "ref-1", "generate");
    }
}
