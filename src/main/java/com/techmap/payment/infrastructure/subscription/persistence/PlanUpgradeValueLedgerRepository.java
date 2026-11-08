package com.techmap.payment.infrastructure.subscription.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface PlanUpgradeValueLedgerRepository extends MongoRepository<PlanUpgradeValueLedgerDocument, String> {
    Optional<PlanUpgradeValueLedgerDocument> findByOrderId(String orderId);
}
