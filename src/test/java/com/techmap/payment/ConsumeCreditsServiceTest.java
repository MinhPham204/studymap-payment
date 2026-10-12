package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.application.credit.service.ConsumeCreditsService;
import com.techmap.payment.application.messaging.PaymentEventPublisher;
import com.techmap.payment.domain.credit.CreditAccount;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConsumeCreditsServiceTest {

    @Mock CreditAccountPersistencePort accountPort;
    @Mock CreditTransactionPersistencePort transactionPort;
    @Mock PaymentEventPublisher eventPublisher;

    @InjectMocks ConsumeCreditsService service;

    private CreditAccount account(long balance) {
        Instant now = Instant.now();
        return new CreditAccount("acc1", "user1", balance, balance, 0L, true, now, now, null);
    }

    private CreditTransaction savedTx() {
        Instant now = Instant.now();
        return new CreditTransaction("tx1", "acc1", TransactionType.USAGE,
                -10, FeatureType.AI_GENERATION, "desc", "ref1", true, now, now, null);
    }

    @Test
    void success_deductsBalanceAndRecordsTransaction() {
        ConsumeCreditsUseCase.ConsumeCommand cmd = new ConsumeCreditsUseCase.ConsumeCommand(
                "user1", FeatureType.AI_GENERATION, 10L, "ref1", "desc");

        when(transactionPort.findByReferenceId("ref1")).thenReturn(Optional.empty());
        when(accountPort.deductBalance("user1", 10L)).thenReturn(Optional.of(account(90)));
        when(transactionPort.save(any())).thenReturn(savedTx());

        var result = service.consume(cmd);

        assertThat(result.newBalance()).isEqualTo(90L);
        assertThat(result.transactionId()).isEqualTo("tx1");
        verify(eventPublisher).publishCreditConsumed("user1", 10L, FeatureType.AI_GENERATION);
    }

    @Test
    void insufficientBalance_throwsAppException() {
        ConsumeCreditsUseCase.ConsumeCommand cmd = new ConsumeCreditsUseCase.ConsumeCommand(
                "user1", FeatureType.AI_GENERATION, 50L, "ref2", "desc");

        when(transactionPort.findByReferenceId("ref2")).thenReturn(Optional.empty());
        when(accountPort.deductBalance("user1", 50L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.consume(cmd))
                .isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getErrorCode())
                        .isEqualTo(ErrorCode.INSUFFICIENT_CREDITS));

        verify(transactionPort, never()).save(any());
    }

    @Test
    void idempotencyByReferenceId_doesNotDoubleDeduct() {
        CreditTransaction existingTx = savedTx();
        ConsumeCreditsUseCase.ConsumeCommand cmd = new ConsumeCreditsUseCase.ConsumeCommand(
                "user1", FeatureType.AI_GENERATION, 10L, "ref1", "desc");

        when(transactionPort.findByReferenceId("ref1")).thenReturn(Optional.of(existingTx));
        when(accountPort.findByUserId("user1")).thenReturn(Optional.of(account(80)));

        var result = service.consume(cmd);

        assertThat(result.transactionId()).isEqualTo("tx1");
        verify(accountPort, never()).deductBalance(anyString(), anyLong());
    }
}
