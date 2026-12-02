package com.techmap.payment.infrastructure.credit.persistence;

import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.infrastructure.credit.mapper.CreditTransactionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class CreditTransactionPersistenceAdapter implements CreditTransactionPersistencePort {

    private final CreditTransactionRepository repository;
    private final MongoTemplate mongoTemplate;

    @Override
    public CreditTransaction save(CreditTransaction transaction) {
        return CreditTransactionMapper.toDomain(
                repository.save(CreditTransactionMapper.toDocument(transaction)));
    }

    @Override
    public Optional<CreditTransaction> findByReferenceId(String referenceId) {
        if (referenceId == null) return Optional.empty();
        return repository.findByReferenceIdAndActiveTrue(referenceId)
                .map(CreditTransactionMapper::toDomain);
    }

    @Override
    public Optional<CreditTransaction> findRefundOf(String usageTransactionId) {
        if (usageTransactionId == null) return Optional.empty();
        return repository.findByRefundOfTransactionIdAndActiveTrue(usageTransactionId)
                .map(CreditTransactionMapper::toDomain);
    }

    @Override
    public Page<CreditTransaction> findByAccountId(String accountId, TransactionType type,
                                                    FeatureType featureType, Instant from, Instant to,
                                                    Pageable pageable) {
        if (from != null && to != null) {
            return repository.findByAccountIdAndActiveTrueAndCreatedAtBetweenOrderByCreatedAtDesc(
                    accountId, from, to, pageable).map(CreditTransactionMapper::toDomain);
        }
        if (type != null && featureType != null) {
            return repository.findByAccountIdAndActiveTrueAndTypeAndFeatureTypeOrderByCreatedAtDesc(
                    accountId, type, featureType, pageable).map(CreditTransactionMapper::toDomain);
        }
        if (type != null) {
            return repository.findByAccountIdAndActiveTrueAndTypeOrderByCreatedAtDesc(
                    accountId, type, pageable).map(CreditTransactionMapper::toDomain);
        }
        if (featureType != null) {
            return repository.findByAccountIdAndActiveTrueAndFeatureTypeOrderByCreatedAtDesc(
                    accountId, featureType, pageable).map(CreditTransactionMapper::toDomain);
        }
        return repository.findByAccountIdAndActiveTrueOrderByCreatedAtDesc(accountId, pageable)
                .map(CreditTransactionMapper::toDomain);
    }

    @Override
    public void softDelete(String id) {
        Query query = Query.query(Criteria.where("_id").is(id));
        Update update = new Update()
                .set("is_active", false)
                .set("deleted_at", Instant.now());
        mongoTemplate.updateFirst(query, update, CreditTransactionDocument.class);
    }
}
