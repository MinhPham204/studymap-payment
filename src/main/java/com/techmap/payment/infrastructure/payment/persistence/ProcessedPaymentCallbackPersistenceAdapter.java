package com.techmap.payment.infrastructure.payment.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
@RequiredArgsConstructor
public class ProcessedPaymentCallbackPersistenceAdapter {
    private final ProcessedPaymentCallbackRepository repository;

    public boolean existsByCallbackIdentity(String callbackIdentity) {
        return repository.findByCallbackIdentity(callbackIdentity).isPresent();
    }

    public void record(String callbackIdentity, String payloadHash, Long orderCode, String outcome) {
        repository.save(ProcessedPaymentCallbackDocument.builder()
                .callbackIdentity(callbackIdentity)
                .payloadHash(payloadHash)
                .orderCode(orderCode)
                .provider("PAYOS")
                .outcome(outcome)
                .receivedAt(Instant.now())
                .build());
    }
}
