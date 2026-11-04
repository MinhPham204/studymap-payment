package com.techmap.payment.infrastructure.payment.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface OrderCodeCounterRepository extends MongoRepository<OrderCodeCounterDocument, String> {
}
