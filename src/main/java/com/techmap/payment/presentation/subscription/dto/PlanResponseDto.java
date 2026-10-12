package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.domain.subscription.PlanType;

public record PlanResponseDto(
        PlanType planType,
        long monthlyCredits,
        int storageGb,
        int aiGenerationsPerMonth,
        double priceUsd,
        String stripePriceId
) {}
