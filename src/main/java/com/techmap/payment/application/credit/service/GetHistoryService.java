package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.credit.port.in.GetHistoryUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.domain.credit.CreditAccount;
import com.techmap.payment.domain.credit.CreditTransaction;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GetHistoryService implements GetHistoryUseCase {

    private final CreditAccountPersistencePort creditAccountPort;
    private final CreditTransactionPersistencePort transactionPort;

    @Override
    public Page<CreditTransaction> getHistory(String userId, Filter filter, Pageable pageable) {
        CreditAccount account = creditAccountPort.findOrCreateByUserId(userId);
        return transactionPort.findByAccountId(
                account.getId(),
                filter.type(),
                filter.featureType(),
                filter.from(),
                filter.to(),
                pageable);
    }
}
