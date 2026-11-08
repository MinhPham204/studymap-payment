package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.application.credit.service.MonthlyFreeCreditService;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GetEffectivePlanLimitsService {
    private final GetCurrentSubscriptionUseCase currentSubscriptionUseCase;
    private final PlanCatalogPort planCatalogPort;
    private final EntitlementPeriodRepository periodRepository;
    private final MonthlyFreeCreditService monthlyFreeCreditService;

    public EffectivePlanLimits getForUser(String userId) {
        PlanType planType = currentSubscriptionUseCase.getCurrent(userId).getPlanType();
        if (planType == PlanType.FREE) monthlyFreeCreditService.ensureCurrentPeriod(userId, java.time.Instant.now());
        var plan = planCatalogPort.findByType(planType).orElseThrow();
        var now = java.time.Instant.now();
        var period = periodRepository
                .findTopByUserIdAndStatusAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
                        userId, "ACTIVE", now, now).orElse(null);
        if (period != null && period.getPeriodId() != null) {
            return new EffectivePlanLimits(plan.planType(), period.getPlanCode(), period.getCreditQuota(),
                    period.getUploadQuotaBytes(), period.getRoadmapQuota(), period.getPeriodId(),
                    period.getCreditUsed(), period.getUploadUsedBytes(), period.getRoadmapsCreated(), true,
                    period.getPeriodStart(), period.getPeriodEnd());
        }
        return new EffectivePlanLimits(plan.planType(), plan.code(), plan.creditsPerPeriod(),
                Math.multiplyExact((long) plan.storageGb(), 1_073_741_824L), plan.maxRoadmaps(), null,
                0, 0, 0, false, null, null);
    }

    public record EffectivePlanLimits(PlanType planType, String planCode,
                                      long creditsPerPeriod, long uploadBytesPerPeriod, long maxRoadmaps,
                                      String periodId, long creditUsed, long uploadUsedBytes,
                                      long roadmapsCreated, boolean periodSnapshot,
                                      java.time.Instant periodStart, java.time.Instant periodEnd) {}
}
