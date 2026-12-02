package com.techmap.payment.application.credit.port.out;

import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Optional;

public interface CreditTransactionPersistencePort {
    CreditTransaction save(CreditTransaction transaction);
    Optional<CreditTransaction> findByReferenceId(String referenceId);
    Optional<CreditTransaction> findRefundOf(String usageTransactionId);
    Page<CreditTransaction> findByAccountId(String accountId, TransactionType type,
                                             FeatureType featureType, Instant from, Instant to,
                                             Pageable pageable);
    void softDelete(String id);
}
