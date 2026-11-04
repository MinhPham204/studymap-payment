package com.techmap.payment.infrastructure.payment.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

public interface PaymentRecordRepository extends MongoRepository<PaymentRecordDocument, String> {
    Optional<PaymentRecordDocument> findByOrderId(String orderId);
    Optional<PaymentRecordDocument> findByProviderTransactionId(String providerTransactionId);
    Page<PaymentRecordDocument> findByUserIdOrderByPaidAtDesc(String userId, Pageable pageable);
}
