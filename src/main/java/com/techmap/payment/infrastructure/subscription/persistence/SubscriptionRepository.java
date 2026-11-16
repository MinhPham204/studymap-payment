package com.techmap.payment.infrastructure.subscription.persistence;

import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SubscriptionRepository extends MongoRepository<SubscriptionDocument, String> {
    Optional<SubscriptionDocument> findByUserIdAndActiveTrue(String userId);
    Optional<SubscriptionDocument> findByProviderSubscriptionIdAndActiveTrue(String providerSubscriptionId);
    List<SubscriptionDocument> findTop100ByPlanTypeInAndStatusInAndActiveTrueAndCurrentPeriodEndLessThanEqualOrderByCurrentPeriodEndAsc(
            List<PlanType> planTypes, List<SubscriptionStatus> statuses, Instant now);
}
