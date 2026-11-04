package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.credit.port.in.AddCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.infrastructure.config.RabbitConfig;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.domain.credit.CreditTransaction;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class AddCreditsService implements AddCreditsUseCase {

    private final CreditAccountPersistencePort accountPort;
    private final CreditTransactionPersistencePort transactionPort;
    private final PaymentOutboxRepository outboxRepository;

    @Override
    @CacheEvict(value = "creditBalance", key = "#command.userId()")
    @Transactional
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

        String eventId = "credit-grant:" + (command.referenceId() == null
                ? saved.getId() : command.referenceId());
        outboxRepository.save(PaymentOutboxDocument.builder().eventId(eventId).eventType("credit.granted")
                .routingKey(RabbitConfig.ROUTING_KEY_CREDIT_GRANTED).aggregateId(command.userId())
                .payload(java.util.Map.of("eventId", eventId, "userId", command.userId(),
                        "amount", command.amount(), "timestamp", now.toString()))
                .status("PENDING").attemptCount(0).nextAttemptAt(now).build());

        return new AddCreditsResponse(account.getBalance(), saved.getId());
    }
}
