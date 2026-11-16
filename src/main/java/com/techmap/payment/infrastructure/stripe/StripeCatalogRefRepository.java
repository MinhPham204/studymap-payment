package com.techmap.payment.infrastructure.stripe;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface StripeCatalogRefRepository extends MongoRepository<StripeCatalogRefDocument, String> {
    Optional<StripeCatalogRefDocument> findByRefKey(String refKey);
}
