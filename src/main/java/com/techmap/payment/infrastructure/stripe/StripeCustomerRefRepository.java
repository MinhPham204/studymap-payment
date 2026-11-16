package com.techmap.payment.infrastructure.stripe;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface StripeCustomerRefRepository extends MongoRepository<StripeCustomerRefDocument, String> {
    Optional<StripeCustomerRefDocument> findByUserId(String userId);
    Optional<StripeCustomerRefDocument> findByCustomerId(String customerId);
}
