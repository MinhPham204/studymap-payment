package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.SubscriptionPersistencePort;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.Subscription;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class GetCurrentSubscriptionService implements GetCurrentSubscriptionUseCase {

    private final SubscriptionPersistencePort subscriptionPersistencePort;
    private final SubscriptionExpiryService expiryService;

    @Override
    public Subscription getCurrent(String userId) {
        expiryService.ensureExpiredForUser(userId, Instant.now());
        return subscriptionPersistencePort.findActiveByUserId(userId)
                .orElseGet(() -> syntheticFreeSubscription(userId));
    }

    private Subscription syntheticFreeSubscription(String userId) {
        Instant now = Instant.now();
        return new Subscription(null, userId, null, null, PlanType.FREE,
                SubscriptionStatus.ACTIVE, now, null, false, true, now, now, null);
    }
}
