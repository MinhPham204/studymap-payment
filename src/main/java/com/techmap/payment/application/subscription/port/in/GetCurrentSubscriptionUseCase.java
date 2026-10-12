package com.techmap.payment.application.subscription.port.in;

import com.techmap.payment.domain.subscription.Subscription;

public interface GetCurrentSubscriptionUseCase {
    Subscription getCurrent(String userId);
}
