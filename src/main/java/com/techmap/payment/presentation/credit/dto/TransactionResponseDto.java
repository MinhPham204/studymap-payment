package com.techmap.payment.presentation.credit.dto;

import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;

import java.time.Instant;

public record TransactionResponseDto(
        String id,
        String accountId,
        TransactionType type,
        long amount,
        FeatureType featureType,
        String description,
        String referenceId,
        Instant createdAt
) {}
