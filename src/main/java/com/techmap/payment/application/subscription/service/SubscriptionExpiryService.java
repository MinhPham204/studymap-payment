package com.techmap.payment.application.subscription.service;

import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "payment.subscription.expiry", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SubscriptionExpiryService {
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionExpirationWriter expirationWriter;

    public void ensureExpiredForUser(String userId, Instant now) {
        subscriptionRepository.findByUserIdAndActiveTrue(userId)
                .filter(subscription -> subscription.getPlanType() != null && subscription.getPlanType().isPaid()
                        && subscription.getStatus() == SubscriptionStatus.ACTIVE
                        && subscription.getCurrentPeriodEnd() != null
                        && !subscription.getCurrentPeriodEnd().isAfter(now))
                .ifPresent(subscription -> expirationWriter.expire(subscription.getId(), userId,
                        subscription.getCurrentPeriodEnd(), now));
    }

    @Scheduled(fixedDelayString = "${payment.subscription.expiry.interval-ms:60000}")
    public void expireEndedSubscriptions() {
        Instant now = Instant.now();
        subscriptionRepository.findTop100ByPlanTypeInAndStatusAndActiveTrueAndCurrentPeriodEndLessThanEqualOrderByCurrentPeriodEndAsc(
                        java.util.Arrays.stream(PlanType.values()).filter(PlanType::isPaid).toList(),
                        SubscriptionStatus.ACTIVE, now)
                .forEach(subscription -> expirationWriter.expire(subscription.getId(), subscription.getUserId(),
                        subscription.getCurrentPeriodEnd(), now));
    }
}
