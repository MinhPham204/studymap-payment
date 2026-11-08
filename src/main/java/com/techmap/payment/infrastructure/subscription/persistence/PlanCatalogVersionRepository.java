package com.techmap.payment.infrastructure.subscription.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface PlanCatalogVersionRepository extends MongoRepository<PlanCatalogVersionDocument, String> {
    Optional<PlanCatalogVersionDocument> findBySequence(long sequence);
}
