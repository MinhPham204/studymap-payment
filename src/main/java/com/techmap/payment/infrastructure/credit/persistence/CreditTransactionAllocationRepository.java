package com.techmap.payment.infrastructure.credit.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface CreditTransactionAllocationRepository
        extends MongoRepository<CreditTransactionAllocationDocument, String> {
    List<CreditTransactionAllocationDocument> findByTransactionIdOrderByCreatedAtAsc(String transactionId);
    List<CreditTransactionAllocationDocument> findByTransactionIdInOrderByCreatedAtAsc(List<String> transactionIds);
}
