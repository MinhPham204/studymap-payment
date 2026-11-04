package com.techmap.payment.infrastructure.messaging;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PaymentOutboxRepository extends MongoRepository<PaymentOutboxDocument, String> {
    Optional<PaymentOutboxDocument> findByEventId(String eventId);
    List<PaymentOutboxDocument> findTop100ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            String status, Instant now);
}
