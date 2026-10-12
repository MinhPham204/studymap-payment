package com.techmap.payment.infrastructure.stripe.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface ProcessedStripeEventRepository extends MongoRepository<ProcessedStripeEventDocument, String> {
    boolean existsByEventId(String eventId);
}
