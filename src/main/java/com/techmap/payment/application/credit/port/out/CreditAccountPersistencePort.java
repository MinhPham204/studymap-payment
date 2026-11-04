package com.techmap.payment.application.credit.port.out;

import com.techmap.payment.domain.credit.CreditAccount;

import java.util.Optional;

public interface CreditAccountPersistencePort {
    CreditAccount findOrCreateByUserId(String userId);
    Optional<CreditAccount> findByUserId(String userId);
    CreditAccount save(CreditAccount account);
    Optional<CreditAccount> deductBalance(String userId, long amount);
    void addBalance(String userId, long amount, long lifetimeEarned);
    CreditAccount updateBalanceProjection(String userId, long availableBalance, long spentAmount);
    void softDelete(String id);
}
