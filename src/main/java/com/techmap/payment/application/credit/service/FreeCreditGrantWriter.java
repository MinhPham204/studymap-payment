package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.config.RabbitConfig;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class FreeCreditGrantWriter {
    private final CreditGrantRepository grantRepository;
    private final CreditAccountPersistencePort accountPort;
    private final CreditTransactionPersistencePort transactionPort;
    private final PaymentOutboxRepository outboxRepository;

    @Transactional
    public CreditGrantDocument create(String userId, String periodKey, Instant startsAt,
                                     Instant expiresAt, Instant issuedAt) {
        return create(userId, periodKey, startsAt, expiresAt, issuedAt, null);
    }

    @Transactional
    public CreditGrantDocument create(String userId, String periodKey, Instant startsAt,
                                      Instant expiresAt, Instant issuedAt, String periodId) {
        String grantKey = "FREE:" + userId + ":" + periodKey;
        CreditGrantDocument grant = grantRepository.save(CreditGrantDocument.builder()
                .userId(userId).source(CreditSource.FREE).originalAmount(50).remainingAmount(50)
                .startsAt(startsAt).expiresAt(expiresAt).periodKey(periodKey).periodId(periodId).grantKey(grantKey)
                .status(CreditGrantStatus.ACTIVE).build());
        var account = accountPort.findOrCreateByUserId(userId);
        accountPort.addBalance(userId, 50, 50);
        transactionPort.save(new CreditTransaction(null, account.getId(), TransactionType.BONUS, 50,
                null, "Monthly FREE credit " + periodKey, "free-credit:" + userId + ":" + periodKey,
                true, issuedAt, issuedAt, null, CreditSource.FREE, expiresAt, java.util.List.of()));
        String eventId = "free-credit:" + userId + ":" + periodKey;
        outboxRepository.save(PaymentOutboxDocument.builder().eventId(eventId).eventType("credit.granted")
                .routingKey(RabbitConfig.ROUTING_KEY_CREDIT_GRANTED).aggregateId(userId)
                .payload(java.util.Map.of("eventId", eventId, "userId", userId, "amount", 50,
                        "source", CreditSource.FREE.name(), "timestamp", issuedAt.toString()))
                .status("PENDING").attemptCount(0).nextAttemptAt(issuedAt).build());
        return grant;
    }
}
