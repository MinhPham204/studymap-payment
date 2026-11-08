package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.domain.subscription.PlanType;
import java.time.Instant;

public record EffectivePlanLimitsDto(PlanType planType, String planCode,
                                     long creditsPerPeriod, int storageGb, long uploadBytesPerPeriod, long maxRoadmaps,
                                     String periodId, long creditUsed, long uploadUsedBytes,
                                     long roadmapsCreated, boolean periodSnapshot,
                                     Instant periodStart, Instant periodEnd) {
}
