package com.techmap.payment.infrastructure.stripe;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface StripeWebhookEventRepository extends MongoRepository<StripeWebhookEventDocument, String> {
    Optional<StripeWebhookEventDocument> findByEventId(String eventId);
}
