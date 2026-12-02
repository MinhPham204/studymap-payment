package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.RefundCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.application.credit.service.CreditGrantRefundWorker;
import com.techmap.payment.domain.credit.*;
import com.techmap.payment.infrastructure.credit.persistence.*;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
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
class CreditGrantRefundWorkerTest {
    @Mock CreditGrantRepository grantRepository;
    @Mock CreditTransactionAllocationRepository allocationRepository;
    @Mock EntitlementPeriodRepository entitlementPeriodRepository;
    @Mock CreditAccountPersistencePort accountPort;
    @Mock CreditTransactionPersistencePort transactionPort;
    @Mock PaymentOutboxRepository outboxRepository;
    private CreditGrantRefundWorker worker;

    private final CreditTransaction usage = new CreditTransaction("usage-1", "account-1", TransactionType.USAGE,
            -100, FeatureType.AI_GENERATION, "generate", "ref-1", true, Instant.now(), null, null);

    @BeforeEach
    void setup() {
        worker = new CreditGrantRefundWorker(grantRepository, allocationRepository, entitlementPeriodRepository,
                accountPort, transactionPort, outboxRepository);
        lenient().when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(
                new CreditAccount("account-1", "user-1", 10, 100, 90, true, null, null, null)));
        lenient().when(accountPort.updateBalanceProjection(eq("user-1"), anyLong(), anyLong()))
                .thenAnswer(call -> new CreditAccount("account-1", "user-1", call.getArgument(1),
                        100, 0, true, null, null, null));
        lenient().when(transactionPort.save(any())).thenAnswer(call -> {
            CreditTransaction tx = call.getArgument(0);
            return new CreditTransaction("refund-tx", tx.getAccountId(), tx.getType(), tx.getAmount(),
                    tx.getFeatureType(), tx.getDescription(), tx.getReferenceId(), true, Instant.now(), null, null,
                    tx.getSource(), tx.getExpiresAt(), tx.getAllocations(), tx.getRequestFingerprint(),
                    tx.getRefundOfTransactionId());
        });
    }

    @Test
    void refundsFullyIntoEachOriginalGrantAcrossSources() {
        CreditGrantDocument pro = grant("pro-1", CreditSource.PRO, 60, 0, CreditGrantStatus.DEPLETED, "period-1");
        CreditGrantDocument purchase = grant("purchase-1", CreditSource.PURCHASE, 50, 10, CreditGrantStatus.ACTIVE, null);
        spent(allocation("pro-1", CreditSource.PRO, 60), allocation("purchase-1", CreditSource.PURCHASE, 40));
        when(grantRepository.findById("pro-1")).thenReturn(Optional.of(pro));
        when(grantRepository.findById("purchase-1")).thenReturn(Optional.of(purchase));
        EntitlementPeriodDocument period = new EntitlementPeriodDocument();
        period.setStatus("ACTIVE");
        period.setCreditUsed(60);
        when(entitlementPeriodRepository.findByPeriodId("period-1")).thenReturn(Optional.of(period));

        var result = worker.refund(command(), usage, "fp");

        assertThat(result.refundedAmount()).isEqualTo(100);
        assertThat(result.newBalance()).isEqualTo(110);
        assertThat(pro.getRemainingAmount()).isEqualTo(60);
        assertThat(pro.getStatus()).isEqualTo(CreditGrantStatus.ACTIVE);
        assertThat(purchase.getRemainingAmount()).isEqualTo(50);
        assertThat(period.getCreditUsed()).isZero();
        ArgumentCaptor<CreditTransaction> ledger = ArgumentCaptor.forClass(CreditTransaction.class);
        verify(transactionPort).save(ledger.capture());
        assertThat(ledger.getValue().getType()).isEqualTo(TransactionType.REFUND);
        assertThat(ledger.getValue().getAmount()).isEqualTo(100);
        assertThat(ledger.getValue().getReferenceId()).isEqualTo("refund-ref-1");
        assertThat(ledger.getValue().getRefundOfTransactionId()).isEqualTo("usage-1");
        verify(accountPort).updateBalanceProjection("user-1", 110, -100);
        verify(outboxRepository).save(argThat(event -> event.getEventId().equals("credit-refund:refund-ref-1")
                && event.getEventType().equals("credit.refunded") && event.getStatus().equals("PENDING")));
    }

    @Test
    void doesNotRestoreAGrantThatExpiredAfterTheUsage() {
        CreditGrantDocument expired = grant("pro-1", CreditSource.PRO, 60, 0, CreditGrantStatus.DEPLETED, null);
        expired.setExpiresAt(Instant.now().minusSeconds(5));
        CreditGrantDocument purchase = grant("purchase-1", CreditSource.PURCHASE, 50, 10, CreditGrantStatus.ACTIVE, null);
        spent(allocation("pro-1", CreditSource.PRO, 60), allocation("purchase-1", CreditSource.PURCHASE, 40));
        when(grantRepository.findById("pro-1")).thenReturn(Optional.of(expired));
        when(grantRepository.findById("purchase-1")).thenReturn(Optional.of(purchase));

        var result = worker.refund(command(), usage, "fp");

        assertThat(result.refundedAmount()).isEqualTo(40);
        assertThat(expired.getRemainingAmount()).isZero();
        assertThat(expired.getStatus()).isEqualTo(CreditGrantStatus.DEPLETED);
        assertThat(purchase.getRemainingAmount()).isEqualTo(50);
        verify(grantRepository, never()).save(expired);
        verify(accountPort).updateBalanceProjection("user-1", 50, -40);
    }

    @Test
    void neverRaisesAGrantAboveItsOriginalAmount() {
        CreditGrantDocument purchase = grant("purchase-1", CreditSource.PURCHASE, 50, 45, CreditGrantStatus.ACTIVE, null);
        spent(allocation("purchase-1", CreditSource.PURCHASE, 40));
        when(grantRepository.findById("purchase-1")).thenReturn(Optional.of(purchase));

        assertThat(worker.refund(command(), usage, "fp").refundedAmount()).isEqualTo(5);
        assertThat(purchase.getRemainingAmount()).isEqualTo(50);
    }

    @Test
    void recordsAZeroRefundWhenNothingCanBeRestored() {
        spent(allocation("gone", CreditSource.PURCHASE, 40));
        when(grantRepository.findById("gone")).thenReturn(Optional.empty());

        var result = worker.refund(command(), usage, "fp");

        assertThat(result.refundedAmount()).isZero();
        verify(transactionPort).save(argThat(tx -> tx.getType() == TransactionType.REFUND && tx.getAmount() == 0));
        verify(grantRepository, never()).save(any());
    }

    @Test
    void refusesInsideTheTransactionWhenTheDebitWasRefundedMeanwhile() {
        when(transactionPort.findRefundOf("usage-1")).thenReturn(Optional.of(usage));

        assertThatThrownBy(() -> worker.refund(command(), usage, "fp"))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        verifyNoInteractions(grantRepository, outboxRepository, allocationRepository);
        verify(transactionPort, never()).save(any());
    }

    @Test
    void rejectsAUsageRowThatBelongsToAnotherAccount() {
        CreditTransaction foreign = new CreditTransaction("usage-9", "account-9", TransactionType.USAGE,
                -5, FeatureType.AI_GENERATION, "x", "ref-9", true, Instant.now(), null, null);

        assertThatThrownBy(() -> worker.refund(command(), foreign, "fp")).isInstanceOf(AppException.class)
                .satisfies(error -> assertThat(((AppException) error).getErrorCode())
                        .isEqualTo(ErrorCode.CREDIT_TRANSACTION_NOT_FOUND));
        verifyNoInteractions(grantRepository, transactionPort, outboxRepository);
    }

    private void spent(CreditTransactionAllocationDocument... docs) {
        when(allocationRepository.findByTransactionIdOrderByCreatedAtAsc("usage-1")).thenReturn(List.of(docs));
    }

    private CreditTransactionAllocationDocument allocation(String grantId, CreditSource source, long amount) {
        return CreditTransactionAllocationDocument.builder().transactionId("usage-1").grantId(grantId)
                .source(source).amount(amount).build();
    }

    private CreditGrantDocument grant(String id, CreditSource source, long original, long remaining,
                                      CreditGrantStatus status, String periodId) {
        return CreditGrantDocument.builder().id(id).userId("user-1").source(source).originalAmount(original)
                .remainingAmount(remaining).startsAt(Instant.now().minusSeconds(3600))
                .expiresAt(Instant.now().plusSeconds(3600)).periodId(periodId)
                .grantKey(source + ":" + id).status(status).version(0L).build();
    }

    private RefundCreditsUseCase.RefundCommand command() {
        return new RefundCreditsUseCase.RefundCommand("user-1", "ref-1", "refund-ref-1", "job failed");
    }
}
