package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.Subscription;

public final class SubscriptionWebMapper {

    private SubscriptionWebMapper() {}

    public static PlanResponseDto toDto(Plan plan) {
        return new PlanResponseDto(plan.code(), plan.displayName(), plan.planType(), plan.amountVnd(),
                plan.periodUnit(), plan.periodCount(), plan.creditsPerPeriod(), plan.storageGb(), plan.maxRoadmaps());
    }

    public static SubscriptionResponseDto toDto(Subscription sub) {
        return new SubscriptionResponseDto(sub.getId(), sub.getUserId(), sub.getPlanType(),
                sub.getStatus(), sub.getCurrentPeriodStart(), sub.getCurrentPeriodEnd(),
                sub.isCancelAtPeriodEnd());
    }
}
