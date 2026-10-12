package com.techmap.payment.application.credit.port.in;

public interface GetBalanceUseCase {
    BalanceResponse getBalance(String userId);

    record BalanceResponse(long balance, long lifetimeEarned, long lifetimeSpent) {}
}
