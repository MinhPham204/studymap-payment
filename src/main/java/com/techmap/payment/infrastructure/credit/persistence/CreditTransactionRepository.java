package com.techmap.payment.infrastructure.credit.persistence;

import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.Optional;

public interface CreditTransactionRepository extends MongoRepository<CreditTransactionDocument, String> {
    Optional<CreditTransactionDocument> findByReferenceIdAndActiveTrue(String referenceId);

    Optional<CreditTransactionDocument> findByRefundOfTransactionIdAndActiveTrue(String refundOfTransactionId);

    Page<CreditTransactionDocument> findByAccountIdAndActiveTrueOrderByCreatedAtDesc(
            String accountId, Pageable pageable);

    Page<CreditTransactionDocument> findByAccountIdAndActiveTrueAndTypeOrderByCreatedAtDesc(
            String accountId, TransactionType type, Pageable pageable);

    Page<CreditTransactionDocument> findByAccountIdAndActiveTrueAndFeatureTypeOrderByCreatedAtDesc(
            String accountId, FeatureType featureType, Pageable pageable);

    Page<CreditTransactionDocument> findByAccountIdAndActiveTrueAndTypeAndFeatureTypeOrderByCreatedAtDesc(
            String accountId, TransactionType type, FeatureType featureType, Pageable pageable);

    Page<CreditTransactionDocument> findByAccountIdAndActiveTrueAndCreatedAtBetweenOrderByCreatedAtDesc(
            String accountId, Instant from, Instant to, Pageable pageable);
}
