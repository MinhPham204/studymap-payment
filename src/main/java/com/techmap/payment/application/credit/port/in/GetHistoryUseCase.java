package com.techmap.payment.application.credit.port.in;

import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;

public interface GetHistoryUseCase {
    Page<CreditTransaction> getHistory(String userId, Filter filter, Pageable pageable);

    record Filter(TransactionType type, FeatureType featureType, Instant from, Instant to) {}
}
