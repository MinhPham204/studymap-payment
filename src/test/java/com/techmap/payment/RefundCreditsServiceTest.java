package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.RefundCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.application.credit.service.CreditGrantRefundWorker;
import com.techmap.payment.application.credit.service.RefundCreditsService;
import com.techmap.payment.domain.credit.CreditAccount;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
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

@ExtendWith(MockitoExtension.class)
class RefundCreditsServiceTest {
    @Mock CreditAccountPersistencePort accountPort;
    @Mock CreditTransactionPersistencePort transactionPort;
    @Mock CreditGrantRefundWorker worker;
    @InjectMocks RefundCreditsService service;

    private final RefundCreditsUseCase.RefundCommand command =
            new RefundCreditsUseCase.RefundCommand("user-1", "ref-1", "refund-1", "job failed");

    private CreditAccount account() {
        return new CreditAccount("account-1", "user-1", 90, 100, 10, true, null, null, null);
    }

    private CreditTransaction usage(String accountId, TransactionType type) {
        return new CreditTransaction("usage-1", accountId, type, -10, FeatureType.AI_GENERATION, "g", "ref-1",
                true, Instant.now(), null, null);
    }

    @Test
    void refundsTheOwnUsageRowOnce() {
        var usage = usage("account-1", TransactionType.USAGE);
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.empty());
        when(transactionPort.findByReferenceId("ref-1")).thenReturn(Optional.of(usage));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));
        when(transactionPort.findRefundOf("usage-1")).thenReturn(Optional.empty());
        var expected = new RefundCreditsUseCase.RefundResponse(100, "refund-tx", 10);
        when(worker.refund(eq(command), eq(usage), any())).thenReturn(expected);

        assertThat(service.refund(command)).isEqualTo(expected);
    }

    @Test
    void sameRefundKeyReturnsThePreviousResultWithoutRefundingAgain() {
        var previous = new CreditTransaction("refund-tx", "account-1", TransactionType.REFUND, 10,
                FeatureType.AI_GENERATION, "d", "refund-1", true, Instant.now(), null, null, null, null,
                List.of(), fingerprint("user-1\nref-1"), "usage-1");
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.of(previous));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));

        var result = service.refund(command);

        assertThat(result.transactionId()).isEqualTo("refund-tx");
        assertThat(result.refundedAmount()).isEqualTo(10);
        assertThat(result.newBalance()).isEqualTo(90);
        verify(worker, never()).refund(any(), any(), any());
    }

    @Test
    void refundKeyReusedForAnotherUsageRowIsAConflict() {
        var previous = new CreditTransaction("refund-tx", "account-1", TransactionType.REFUND, 10,
                FeatureType.AI_GENERATION, "d", "refund-1", true, Instant.now(), null, null, null, null,
                List.of(), fingerprint("user-1\nother-ref"), "usage-2");
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.of(previous));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));

        assertThatThrownBy(() -> service.refund(command)).isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getErrorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_CONFLICT));
    }

    @Test
    void secondRefundWithADifferentKeyIsRejected() {
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.empty());
        when(transactionPort.findByReferenceId("ref-1")).thenReturn(Optional.of(usage("account-1", TransactionType.USAGE)));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));
        when(transactionPort.findRefundOf("usage-1")).thenReturn(Optional.of(
                usage("account-1", TransactionType.REFUND)));

        assertThatThrownBy(() -> service.refund(command)).isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getErrorCode()).isEqualTo(ErrorCode.DUPLICATE_TRANSACTION));
        verify(worker, never()).refund(any(), any(), any());
    }

    @Test
    void usageOfAnotherUserIsReportedAsNotFound() {
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.empty());
        when(transactionPort.findByReferenceId("ref-1")).thenReturn(Optional.of(usage("account-9", TransactionType.USAGE)));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));

        assertNotFound();
    }

    @Test
    void missingOrNonUsageRowIsReportedAsNotFound() {
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.empty());
        when(transactionPort.findByReferenceId("ref-1")).thenReturn(Optional.of(usage("account-1", TransactionType.PURCHASE)));

        assertNotFound();
    }

    @Test
    void concurrentDuplicateReturnsTheWinnersResult() {
        var usage = usage("account-1", TransactionType.USAGE);
        var winner = new CreditTransaction("refund-tx", "account-1", TransactionType.REFUND, 10,
                FeatureType.AI_GENERATION, "d", "refund-1", true, Instant.now(), null, null, null, null,
                List.of(), fingerprint("user-1\nref-1"), "usage-1");
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.empty(), Optional.of(winner));
        when(transactionPort.findByReferenceId("ref-1")).thenReturn(Optional.of(usage));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));
        when(transactionPort.findRefundOf("usage-1")).thenReturn(Optional.empty());
        when(worker.refund(any(), any(), any())).thenThrow(new DuplicateKeyException("dup"));

        assertThat(service.refund(command).transactionId()).isEqualTo("refund-tx");
    }

    @Test
    void aRetryThatFindsTheDebitAlreadyRefundedDoesNotRefundTwice() {
        var usage = usage("account-1", TransactionType.USAGE);
        var winner = new CreditTransaction("refund-tx", "account-1", TransactionType.REFUND, 10,
                FeatureType.AI_GENERATION, "d", "refund-1", true, Instant.now(), null, null, null, null,
                List.of(), fingerprint("user-1\nref-1"), "usage-1");
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.empty(), Optional.of(winner));
        when(transactionPort.findByReferenceId("ref-1")).thenReturn(Optional.of(usage));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));
        when(transactionPort.findRefundOf("usage-1")).thenReturn(Optional.empty());
        when(worker.refund(any(), any(), any()))
                .thenThrow(new OptimisticLockingFailureException("busy"))
                .thenThrow(new DuplicateKeyException("already refunded"));

        assertThat(service.refund(command).transactionId()).isEqualTo("refund-tx");
        verify(worker, times(2)).refund(any(), any(), any());
    }

    @Test
    void aMongoWriteConflictIsRetriedAndTheLoserLearnsTheDebitWasRefunded() {
        var usage = usage("account-1", TransactionType.USAGE);
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.empty());
        when(transactionPort.findByReferenceId("ref-1")).thenReturn(Optional.of(usage));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));
        when(transactionPort.findRefundOf("usage-1")).thenReturn(Optional.empty());
        when(worker.refund(any(), any(), any()))
                .thenThrow(writeConflict())
                .thenThrow(new DuplicateKeyException("already refunded"));

        assertThatThrownBy(() -> service.refund(command)).isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getErrorCode()).isEqualTo(ErrorCode.DUPLICATE_TRANSACTION));
        verify(worker, times(2)).refund(any(), any(), any());
    }

    @Test
    void otherDatabaseFailuresAreNotRetried() {
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.empty());
        when(transactionPort.findByReferenceId("ref-1")).thenReturn(Optional.of(usage("account-1", TransactionType.USAGE)));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));
        when(transactionPort.findRefundOf("usage-1")).thenReturn(Optional.empty());
        when(worker.refund(any(), any(), any()))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("schema"));

        assertThatThrownBy(() -> service.refund(command))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        verify(worker, times(1)).refund(any(), any(), any());
    }

    private static org.springframework.dao.DataIntegrityViolationException writeConflict() {
        var conflict = new com.mongodb.MongoException(112, "WriteConflict");
        return new org.springframework.dao.DataIntegrityViolationException("write conflict", conflict);
    }

    @Test
    void retriesOptimisticLockConflictsThenGivesUp() {
        when(transactionPort.findByReferenceId("refund-1")).thenReturn(Optional.empty());
        when(transactionPort.findByReferenceId("ref-1")).thenReturn(Optional.of(usage("account-1", TransactionType.USAGE)));
        when(accountPort.findByUserId("user-1")).thenReturn(Optional.of(account()));
        when(transactionPort.findRefundOf("usage-1")).thenReturn(Optional.empty());
        when(worker.refund(any(), any(), any())).thenThrow(new OptimisticLockingFailureException("busy"));

        assertThatThrownBy(() -> service.refund(command)).isInstanceOf(OptimisticLockingFailureException.class);
        ArgumentCaptor<String> fp = ArgumentCaptor.forClass(String.class);
        verify(worker, times(5)).refund(any(), any(), fp.capture());
    }

    private void assertNotFound() {
        assertThatThrownBy(() -> service.refund(command)).isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getErrorCode())
                        .isEqualTo(ErrorCode.CREDIT_TRANSACTION_NOT_FOUND));
        verify(worker, never()).refund(any(), any(), any());
    }

    private String fingerprint(String canonical) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
