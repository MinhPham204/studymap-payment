package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.application.messaging.PaymentEventPublisher;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ConsumeCreditsService implements ConsumeCreditsUseCase {

    private final CreditAccountPersistencePort accountPort;
    private final CreditTransactionPersistencePort transactionPort;
    private final PaymentEventPublisher eventPublisher;

    @Override
    @CacheEvict(value = "creditBalance", key = "#command.userId()")
    public ConsumeResponse consume(ConsumeCommand command) {
        // Idempotency: return existing result if referenceId already processed
        Optional<CreditTransaction> existing = transactionPort.findByReferenceId(command.referenceId());
        if (existing.isPresent()) {
            CreditTransaction tx = existing.get();
            long balance = accountPort.findByUserId(command.userId())
                    .map(a -> a.getBalance())
                    .orElse(0L);
            return new ConsumeResponse(balance, tx.getId());
        }

        // Atomic deduction via findAndModify with balance condition
        var updatedAccount = accountPort.deductBalance(command.userId(), command.amount())
                .orElseThrow(() -> new AppException(ErrorCode.INSUFFICIENT_CREDITS));

        Instant now = Instant.now();
        CreditTransaction tx = new CreditTransaction(
                null, updatedAccount.getId(), TransactionType.USAGE,
                -command.amount(), command.featureType(),
                command.description(), command.referenceId(),
                true, now, now, null);
        CreditTransaction saved = transactionPort.save(tx);

        eventPublisher.publishCreditConsumed(command.userId(), command.amount(), command.featureType());

        return new ConsumeResponse(updatedAccount.getBalance(), saved.getId());
    }
}
