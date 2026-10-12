package com.techmap.payment.infrastructure.credit.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface CreditAccountRepository extends MongoRepository<CreditAccountDocument, String> {
    Optional<CreditAccountDocument> findByUserIdAndActiveTrue(String userId);
}
