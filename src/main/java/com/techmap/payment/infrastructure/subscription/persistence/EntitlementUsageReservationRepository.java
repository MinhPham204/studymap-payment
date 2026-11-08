package com.techmap.payment.infrastructure.subscription.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface EntitlementUsageReservationRepository extends MongoRepository<EntitlementUsageReservationDocument, String> {}
