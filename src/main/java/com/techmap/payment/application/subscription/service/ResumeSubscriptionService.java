package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.in.ResumeSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class ResumeSubscriptionService implements ResumeSubscriptionUseCase {
    private final CardSubscriptionResolver resolver;
    private final SubscriptionBillingPort billing;
    private final SubscriptionRepository subscriptions;

    @Override
    public void resumeSubscription(String userId) {
        Instant now = Instant.now();
        SubscriptionDocument subscription = resolver.requireRunning(userId, now);
        if (!subscription.isCancelAtPeriodEnd() && subscription.getStatus() != SubscriptionStatus.CANCELLED) return;
        Instant end = subscription.getCurrentPeriodEnd();
        // Subscription da bi huy han hoac da het ky khong the bat lai; phai dang ky moi.
        if (subscription.getStatus() == SubscriptionStatus.CANCELLED || (end != null && !end.isAfter(now))) {
            throw new AppException(ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE,
                    "The subscription is already cancelled or its period has ended; subscribe again instead");
        }
        billing.setCancelAtPeriodEnd(subscription.getProviderSubscriptionId(), false);
        subscription.setCancelAtPeriodEnd(false);
        subscriptions.save(subscription);
    }
}
