package com.techmap.payment.application.subscription.port.in;

import com.techmap.payment.domain.subscription.PlanType;

public interface CreateSubscriptionUseCase {
    CreateSubscriptionResponse createSubscription(String userId, PlanType planType);

    record CreateSubscriptionResponse(String checkoutUrl) {}
}
