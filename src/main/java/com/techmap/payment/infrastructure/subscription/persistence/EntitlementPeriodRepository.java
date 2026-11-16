package com.techmap.payment.infrastructure.subscription.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.Optional;

public interface EntitlementPeriodRepository extends MongoRepository<EntitlementPeriodDocument, String> {
    Optional<EntitlementPeriodDocument> findByUserIdAndStatus(String userId, String status);
    Optional<EntitlementPeriodDocument> findBySourceOrderId(String sourceOrderId);
    Optional<EntitlementPeriodDocument> findByPeriodId(String periodId);
    Optional<EntitlementPeriodDocument> findTopBySubscriptionIdOrderByPeriodStartDesc(String subscriptionId);
    Optional<EntitlementPeriodDocument> findTopBySubscriptionIdAndStatusOrderByPeriodStartDesc(String subscriptionId, String status);
    Optional<EntitlementPeriodDocument> findByUserIdAndStatusAndPlanTypeIn(String userId, String status,
            java.util.List<com.techmap.payment.domain.subscription.PlanType> planTypes);
    Optional<EntitlementPeriodDocument> findTopByUserIdAndStatusAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
            String userId, String status, java.time.Instant nowStart, java.time.Instant nowEnd);
    Optional<EntitlementPeriodDocument> findTopByUserIdAndStatusAndPlanTypeInAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
            String userId, String status, java.util.List<com.techmap.payment.domain.subscription.PlanType> planTypes,
            java.time.Instant nowStart, java.time.Instant nowEnd);
}
