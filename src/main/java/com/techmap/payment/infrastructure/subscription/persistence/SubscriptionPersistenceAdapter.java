package com.techmap.payment.infrastructure.subscription.persistence;

import com.techmap.payment.application.subscription.port.out.SubscriptionPersistencePort;
import com.techmap.payment.domain.subscription.Subscription;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class SubscriptionPersistenceAdapter implements SubscriptionPersistencePort {

    private final SubscriptionRepository repository;
    private final MongoTemplate mongoTemplate;

    @Override
    public Optional<Subscription> findActiveByUserId(String userId) {
        return repository.findByUserIdAndActiveTrue(userId)
                .map(SubscriptionMapper::toDomain);
    }

    @Override
    public Subscription save(Subscription subscription) {
        return SubscriptionMapper.toDomain(
                repository.save(SubscriptionMapper.toDocument(subscription)));
    }

    @Override
    public void softDelete(String id) {
        Query query = Query.query(Criteria.where("_id").is(id));
        Update update = new Update().set("is_active", false).set("deleted_at", Instant.now());
        mongoTemplate.updateFirst(query, update, SubscriptionDocument.class);
    }
}
