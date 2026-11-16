package com.techmap.payment.application.subscription.port.in;

import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PlanType;

public interface CreateSubscriptionUseCase {
    /** @param channel kenh thanh toan; null hoac STRIPE (the). PayOS dung /payment-orders. */
    CreateSubscriptionResponse createSubscription(String userId, PlanType planType,
                                                  BillingChannel channel, String requestKey);

    record CreateSubscriptionResponse(String checkoutUrl, String orderId) {}
}
