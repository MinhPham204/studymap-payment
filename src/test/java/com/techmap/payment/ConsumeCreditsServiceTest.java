package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.service.ConsumeCreditsService;
import com.techmap.payment.application.credit.service.CreditGrantDebitWorker;
import com.techmap.payment.domain.credit.CreditAccount;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConsumeCreditsServiceTest {

    @Mock CreditAccountPersistencePort accountPort;
    @Mock com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort transactionPort;
    @Mock CreditGrantDebitWorker debitWorker;

    @InjectMocks ConsumeCreditsService service;

    private CreditAccount account(long balance) {
        Instant now = Instant.now();
        return new CreditAccount("acc1", "user1", balance, balance, 0L, true, now, now, null);
    }

    @Test
    void success_deductsBalanceAndRecordsTransaction() {
        ConsumeCreditsUseCase.ConsumeCommand cmd = new ConsumeCreditsUseCase.ConsumeCommand(
                "user1", FeatureType.AI_GENERATION, 10L, "ref1", "desc");

        when(transactionPort.findByReferenceId("ref1")).thenReturn(Optional.empty());
        when(debitWorker.debit(eq(cmd), any())).thenReturn(new ConsumeCreditsUseCase.ConsumeResponse(90, "tx1"));

        var result = service.consume(cmd);

        assertThat(result.newBalance()).isEqualTo(90L);
        assertThat(result.transactionId()).isEqualTo("tx1");
        verify(debitWorker).debit(eq(cmd), any());
    }

    @Test
    void insufficientBalance_throwsAppException() {
        ConsumeCreditsUseCase.ConsumeCommand cmd = new ConsumeCreditsUseCase.ConsumeCommand(
                "user1", FeatureType.AI_GENERATION, 50L, "ref2", "desc");

        when(transactionPort.findByReferenceId("ref2")).thenReturn(Optional.empty());
        when(debitWorker.debit(eq(cmd), any())).thenThrow(new AppException(ErrorCode.INSUFFICIENT_CREDITS));

        assertThatThrownBy(() -> service.consume(cmd))
                .isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getErrorCode())
                        .isEqualTo(ErrorCode.INSUFFICIENT_CREDITS));

        verify(debitWorker).debit(eq(cmd), any());
    }

    @Test
    void idempotencyByReferenceId_doesNotDoubleDeduct() {
        Instant now = Instant.now();
        CreditTransaction existingTx = new CreditTransaction("tx1", "acc1", TransactionType.USAGE,
                -10, FeatureType.AI_GENERATION, "desc", "ref1", true, now, now, null,
                null, null, java.util.List.of(), fingerprint("user1", FeatureType.AI_GENERATION, 10, "desc"));
        ConsumeCreditsUseCase.ConsumeCommand cmd = new ConsumeCreditsUseCase.ConsumeCommand(
                "user1", FeatureType.AI_GENERATION, 10L, "ref1", "desc");

        when(transactionPort.findByReferenceId("ref1")).thenReturn(Optional.of(existingTx));
        when(accountPort.findByUserId("user1")).thenReturn(Optional.of(account(80)));

        var result = service.consume(cmd);

        assertThat(result.transactionId()).isEqualTo("tx1");
        verify(debitWorker, never()).debit(any(), any());
    }

    @Test
    void retriesDebitAfterOptimisticGrantConflict() {
        ConsumeCreditsUseCase.ConsumeCommand cmd = new ConsumeCreditsUseCase.ConsumeCommand(
                "user1", FeatureType.AI_GENERATION, 10L, "ref-retry", "desc");
        when(transactionPort.findByReferenceId("ref-retry")).thenReturn(Optional.empty());
        when(debitWorker.debit(eq(cmd), any())).thenThrow(new OptimisticLockingFailureException("grant version changed"))
                .thenReturn(new ConsumeCreditsUseCase.ConsumeResponse(90, "tx-retry"));

        var response = service.consume(cmd);

        assertThat(response.transactionId()).isEqualTo("tx-retry");
        verify(debitWorker, org.mockito.Mockito.times(2)).debit(eq(cmd), any());
    }

    @Test
    void reusingReferenceForDifferentPayloadOrAnotherUserReturnsConflict() {
        Instant now = Instant.now();
        CreditTransaction existing = new CreditTransaction("tx1", "acc1", TransactionType.USAGE,
                -10, FeatureType.AI_GENERATION, "desc", "shared-ref", true, now, now, null,
                null, null, java.util.List.of(), fingerprint("user1", FeatureType.AI_GENERATION, 10, "desc"));
        when(transactionPort.findByReferenceId("shared-ref")).thenReturn(Optional.of(existing));
        when(accountPort.findByUserId("user1")).thenReturn(Optional.of(account(90)));
        var changedPayload = new ConsumeCreditsUseCase.ConsumeCommand(
                "user1", FeatureType.AI_GENERATION, 11, "shared-ref", "desc");

        assertThatThrownBy(() -> service.consume(changedPayload)).isInstanceOf(AppException.class)
                .satisfies(error -> assertThat(((AppException) error).getErrorCode())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_CONFLICT));

        when(accountPort.findByUserId("user2")).thenReturn(Optional.of(
                new CreditAccount("account-user2", "user2", 90, 90, 0, true, now, now, null)));
        var otherUser = new ConsumeCreditsUseCase.ConsumeCommand(
                "user2", FeatureType.AI_GENERATION, 10, "shared-ref", "desc");
        assertThatThrownBy(() -> service.consume(otherUser)).isInstanceOf(AppException.class)
                .satisfies(error -> assertThat(((AppException) error).getErrorCode())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_CONFLICT));
        verify(debitWorker, never()).debit(any(), any());
    }

    private String fingerprint(String user, FeatureType feature, long amount, String description) {
        try {
            String input = user + "\n" + feature + "\n" + amount + "\n" + description;
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
