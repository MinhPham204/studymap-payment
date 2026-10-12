package com.techmap.payment.application.subscription.port.out;

import com.techmap.payment.domain.subscription.Subscription;

import java.util.Optional;

public interface SubscriptionPersistencePort {
    Optional<Subscription> findActiveByUserId(String userId);
    Subscription save(Subscription subscription);
    void softDelete(String id);
}
