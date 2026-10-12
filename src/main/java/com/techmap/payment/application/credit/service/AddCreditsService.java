package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.credit.port.in.AddCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.application.messaging.PaymentEventPublisher;
import com.techmap.payment.domain.credit.CreditTransaction;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class AddCreditsService implements AddCreditsUseCase {

    private final CreditAccountPersistencePort accountPort;
    private final CreditTransactionPersistencePort transactionPort;
    private final PaymentEventPublisher eventPublisher;

    @Override
    @CacheEvict(value = "creditBalance", key = "#command.userId()")
    public AddCreditsResponse addCredits(AddCreditsCommand command) {
        accountPort.addBalance(command.userId(), command.amount(), command.amount());

        Instant now = Instant.now();
        var account = accountPort.findOrCreateByUserId(command.userId());
        CreditTransaction tx = new CreditTransaction(
                null, account.getId(), command.type(),
                command.amount(), command.featureType(),
                command.description(), command.referenceId(),
                true, now, now, null);
        CreditTransaction saved = transactionPort.save(tx);

        eventPublisher.publishCreditGranted(command.userId(), command.amount());

        return new AddCreditsResponse(account.getBalance(), saved.getId());
    }
}
