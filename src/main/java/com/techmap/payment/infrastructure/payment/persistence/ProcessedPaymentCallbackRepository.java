package com.techmap.payment.infrastructure.payment.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface ProcessedPaymentCallbackRepository extends MongoRepository<ProcessedPaymentCallbackDocument, String> {
    Optional<ProcessedPaymentCallbackDocument> findByCallbackIdentity(String callbackIdentity);
}
