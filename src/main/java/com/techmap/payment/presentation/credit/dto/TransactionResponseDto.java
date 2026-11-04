package com.techmap.payment.presentation.credit.dto;

import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.domain.credit.CreditSource;

import java.time.Instant;
import java.util.List;

public record TransactionResponseDto(
        String id,
        String accountId,
        TransactionType type,
        long amount,
        FeatureType featureType,
        String description,
        String referenceId,
        Instant createdAt,
        CreditSource source,
        Instant expiresAt,
        List<AllocationDto> allocations
) {
    public record AllocationDto(CreditSource source, long amount, Instant expiresAt) {}
}
