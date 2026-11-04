package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.credit.port.in.GetHistoryUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.domain.credit.CreditAccount;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.CreditAllocation;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionAllocationRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GetHistoryService implements GetHistoryUseCase {

    private final CreditAccountPersistencePort creditAccountPort;
    private final CreditTransactionPersistencePort transactionPort;
    private final CreditTransactionAllocationRepository allocationRepository;
    private final CreditGrantRepository grantRepository;

    @Override
    public Page<CreditTransaction> getHistory(String userId, Filter filter, Pageable pageable) {
        CreditAccount account = creditAccountPort.findOrCreateByUserId(userId);
        return transactionPort.findByAccountId(
                account.getId(),
                filter.type(),
                filter.featureType(),
                filter.from(),
                filter.to(),
                pageable).map(this::withAttribution);
    }

    private CreditTransaction withAttribution(CreditTransaction transaction) {
        var allocations = allocationRepository.findByTransactionIdOrderByCreatedAtAsc(transaction.getId()).stream()
                .map(allocation -> new CreditAllocation(allocation.getSource(), allocation.getAmount(),
                        grantRepository.findById(allocation.getGrantId())
                                .map(grant -> grant.getExpiresAt()).orElse(null)))
                .toList();
        return transaction.withAttribution(transaction.getSource(), transaction.getExpiresAt(), allocations);
    }
}
