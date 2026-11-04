package com.techmap.payment.domain.subscription;

public record Plan(String code, String displayName, PlanType planType, long amountVnd,
                   PeriodUnit periodUnit, int periodCount, long creditsPerPeriod,
                   int storageGb, int maxRoadmaps, boolean active, boolean visible) {
}
