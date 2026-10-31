package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.subscription.port.in.GetCurrentPlanLimitsUseCase;
import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.domain.subscription.PlanLimits;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GetCurrentPlanLimitsService implements GetCurrentPlanLimitsUseCase {
    private final GetCurrentSubscriptionUseCase subscriptions;
    private final PlanCatalogPort catalog;

    @Override
    public PlanLimits getCurrentLimits(String userId) {
        if (userId == null || userId.isBlank()) throw new AppException(ErrorCode.UNAUTHENTICATED);
        var subscription = subscriptions.getCurrent(userId); // existing synthetic FREE is read-only
        if (subscription == null || subscription.getPlanType() == null)
            throw new AppException(ErrorCode.PLAN_LIMITS_UNAVAILABLE);
        var plan = catalog.findByType(subscription.getPlanType())
                .orElseThrow(() -> new AppException(ErrorCode.PLAN_LIMITS_UNAVAILABLE));
        if (plan.getMaxRoadmaps() == null || plan.getMaxRoadmaps() < -1 || plan.getStorageGb() <= 0) {
            throw new AppException(ErrorCode.PLAN_LIMITS_UNAVAILABLE);
        }
        return new PlanLimits(plan.getMaxRoadmaps(), Math.multiplyExact((long) plan.getStorageGb(), 1024L * 1024 * 1024));
    }
}
