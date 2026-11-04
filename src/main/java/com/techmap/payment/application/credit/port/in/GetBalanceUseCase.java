package com.techmap.payment.application.credit.port.in;

import com.techmap.payment.domain.credit.CreditSource;

import java.time.Instant;
import java.util.List;

public interface GetBalanceUseCase {
    BalanceResponse getBalance(String userId);

    record BalanceResponse(long balance, long lifetimeEarned, long lifetimeSpent,
                           List<SourceBalance> breakdown) {}
    record SourceBalance(CreditSource source, long balance, Instant nextExpiryAt) {}
}
