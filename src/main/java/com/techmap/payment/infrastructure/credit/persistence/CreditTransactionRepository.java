package com.techmap.payment.infrastructure.credit.persistence;

import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface CreditTransactionRepository extends MongoRepository<CreditTransactionDocument, String> {
    Optional<CreditTransactionDocument> findByReferenceIdAndActiveTrue(String referenceId);

    @Query("{ 'account_id': ?0, 'is_active': true, " +
           "'type': { $cond: [ { $eq: [?1, null] }, { $exists: true }, ?1 ] }, " +
           "'feature_type': { $cond: [ { $eq: [?2, null] }, { $exists: true }, ?2 ] } }")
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
