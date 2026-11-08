package com.techmap.payment.presentation.admin.catalog.dto;

import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record AdminPlanDto(
        @NotBlank String code,
        @NotBlank String displayName,
        @NotNull PlanType planType,
        @Min(0) long amountVnd,
        @NotNull PeriodUnit periodUnit,
        @Min(1) int periodCount,
        @Min(0) long creditsPerPeriod,
        @Min(0) int storageGb,
        @Min(-1) int maxRoadmaps,
        boolean active,
        boolean visible) {
    public static AdminPlanDto from(Plan plan) {
        return new AdminPlanDto(plan.code(), plan.displayName(), plan.planType(), plan.amountVnd(),
                plan.periodUnit(), plan.periodCount(), plan.creditsPerPeriod(), plan.storageGb(),
                plan.maxRoadmaps(), plan.active(), plan.visible());
    }

    public Plan toDomain() {
        return new Plan(code, displayName, planType, amountVnd, periodUnit, periodCount,
                creditsPerPeriod, storageGb, maxRoadmaps, active, visible);
    }
}
