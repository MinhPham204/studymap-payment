package com.techmap.payment.infrastructure.subscription.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface SubscriptionRepository extends MongoRepository<SubscriptionDocument, String> {
    Optional<SubscriptionDocument> findByUserIdAndActiveTrue(String userId);
}
