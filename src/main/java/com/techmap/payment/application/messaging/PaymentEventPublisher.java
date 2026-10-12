package com.techmap.payment.application.messaging;

import com.techmap.payment.domain.credit.FeatureType;

public interface PaymentEventPublisher {
    void publishCreditGranted(String userId, long amount);
    void publishCreditConsumed(String userId, long amount, FeatureType featureType);
    void publishSubscriptionCreated(String userId, String planType);
    void publishSubscriptionCancelled(String userId, String planType);
}
