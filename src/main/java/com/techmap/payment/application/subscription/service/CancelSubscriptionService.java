package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.subscription.port.in.CancelSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Huy gia han vao cuoi ky cho subscription the: quyen loi giu nguyen toi het ky, khong hoan tien tu dong.
 * Lap lai la an toan (idempotent).
 */
@Service
@RequiredArgsConstructor
public class CancelSubscriptionService implements CancelSubscriptionUseCase {
    private final CardSubscriptionResolver resolver;
    private final SubscriptionBillingPort billing;
    private final SubscriptionRepository subscriptions;

    @Override
    public void cancelSubscription(String userId) {
        SubscriptionDocument subscription = resolver.requireRunning(userId, Instant.now());
        if (subscription.isCancelAtPeriodEnd()) return;
        billing.setCancelAtPeriodEnd(subscription.getProviderSubscriptionId(), true);
        subscription.setCancelAtPeriodEnd(true);
        subscriptions.save(subscription);
    }
}
