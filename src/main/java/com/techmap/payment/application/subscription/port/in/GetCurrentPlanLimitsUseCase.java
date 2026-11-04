package com.techmap.payment.application.subscription.port.in;
import com.techmap.payment.domain.subscription.PlanLimits;
public interface GetCurrentPlanLimitsUseCase {
    PlanLimits getCurrentLimits(String userId);
}
