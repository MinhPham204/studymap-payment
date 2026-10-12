package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.credit.port.in.GetBalanceUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.domain.credit.CreditAccount;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GetBalanceService implements GetBalanceUseCase {

    private final CreditAccountPersistencePort creditAccountPersistencePort;

    @Override
    @Cacheable(value = "creditBalance", key = "#userId")
    public BalanceResponse getBalance(String userId) {
        CreditAccount account = creditAccountPersistencePort.findOrCreateByUserId(userId);
        return new BalanceResponse(account.getBalance(), account.getLifetimeEarned(), account.getLifetimeSpent());
    }
}
