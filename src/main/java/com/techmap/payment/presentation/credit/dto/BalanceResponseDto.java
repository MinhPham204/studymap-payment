package com.techmap.payment.presentation.credit.dto;

import com.techmap.payment.domain.credit.CreditSource;

import java.time.Instant;
import java.util.List;

public record BalanceResponseDto(long balance, long lifetimeEarned, long lifetimeSpent,
                                 List<SourceBalanceDto> breakdown) {
    public record SourceBalanceDto(CreditSource source, long balance, Instant nextExpiryAt) {}
}
