package com.techmap.payment.infrastructure.stripe.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface StripeCustomerRepository extends MongoRepository<StripeCustomerDocument, String> {
    Optional<StripeCustomerDocument> findByUserId(String userId);
}
