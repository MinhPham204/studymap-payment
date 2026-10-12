package com.techmap.payment.infrastructure.stripe.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface PaymentHistoryRepository extends MongoRepository<PaymentHistoryDocument, String> {
    Page<PaymentHistoryDocument> findByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);
}
