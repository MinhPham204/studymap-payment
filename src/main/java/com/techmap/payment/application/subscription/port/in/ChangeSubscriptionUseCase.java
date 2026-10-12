package com.techmap.payment.application.subscription.port.in;

import com.techmap.payment.domain.subscription.PlanType;

public interface ChangeSubscriptionUseCase {
    void changeSubscription(String userId, PlanType newPlanType);
}
