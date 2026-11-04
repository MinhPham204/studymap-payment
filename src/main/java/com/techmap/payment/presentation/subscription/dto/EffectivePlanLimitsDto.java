package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.domain.subscription.PlanType;

public record EffectivePlanLimitsDto(PlanType planType, String planCode,
                                     long creditsPerPeriod, int storageGb, int maxRoadmaps) {
}
