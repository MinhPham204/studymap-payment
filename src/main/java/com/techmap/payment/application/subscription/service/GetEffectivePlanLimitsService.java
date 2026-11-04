package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.PlanType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GetEffectivePlanLimitsService {
    private final GetCurrentSubscriptionUseCase currentSubscriptionUseCase;
    private final PlanCatalogPort planCatalogPort;

    public EffectivePlanLimits getForUser(String userId) {
        PlanType planType = currentSubscriptionUseCase.getCurrent(userId).getPlanType();
        var plan = planCatalogPort.findByType(planType).orElseThrow();
        return new EffectivePlanLimits(plan.planType(), plan.code(), plan.creditsPerPeriod(),
                plan.storageGb(), plan.maxRoadmaps());
    }

    public record EffectivePlanLimits(PlanType planType, String planCode,
                                      long creditsPerPeriod, int storageGb, int maxRoadmaps) {}
}
