package com.techmap.payment.infrastructure.subscription.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.Optional;

public interface RenewalReminderRepository extends MongoRepository<RenewalReminderDocument, String> {
    Optional<RenewalReminderDocument> findByUserIdAndExpiredPeriodEnd(String userId, Instant expiredPeriodEnd);
    Optional<RenewalReminderDocument> findByEventId(String eventId);
    Optional<RenewalReminderDocument> findTopByUserIdOrderByExpiredPeriodEndDesc(String userId);
}
