package com.techmap.payment.infrastructure.subscription.persistence;

import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.data.mongodb.repository.Update;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SubscriptionRepository extends MongoRepository<SubscriptionDocument, String> {
    Optional<SubscriptionDocument> findByUserIdAndActiveTrue(String userId);
    Optional<SubscriptionDocument> findByProviderSubscriptionIdAndActiveTrue(String providerSubscriptionId);

    @Query("{'_id': ?0, 'provider_subscription_id': ?1, 'is_active': true, 'plan_type': {$in: ?2}}")
    @Update("{$set: {'status': ?3, 'cancel_at_period_end': ?4, 'billing_channel': 'STRIPE', 'updated_at': ?5}}")
    long syncStripeSubscriptionStatus(String id, String providerSubscriptionId, List<PlanType> paidPlans,
                                      SubscriptionStatus status, boolean cancelAtPeriodEnd, Instant updatedAt);

    List<SubscriptionDocument> findTop100ByPlanTypeInAndStatusInAndActiveTrueAndCurrentPeriodEndLessThanEqualOrderByCurrentPeriodEndAsc(
            List<PlanType> planTypes, List<SubscriptionStatus> statuses, Instant now);
}
