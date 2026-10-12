package com.techmap.payment.infrastructure.stripe.persistence;

import com.techmap.payment.application.payment.port.out.StripeCustomerPersistencePort;
import com.techmap.payment.domain.stripe.StripeCustomerMapping;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class StripeCustomerPersistenceAdapter implements StripeCustomerPersistencePort {

    private final StripeCustomerRepository repository;

    @Override
    public Optional<StripeCustomerMapping> findByUserId(String userId) {
        return repository.findByUserId(userId).map(this::toDomain);
    }

    @Override
    public StripeCustomerMapping save(StripeCustomerMapping mapping) {
        StripeCustomerDocument doc = StripeCustomerDocument.builder()
                .id(mapping.getId())
                .userId(mapping.getUserId())
                .stripeCustomerId(mapping.getStripeCustomerId())
                .active(mapping.isActive())
                .build();
        return toDomain(repository.save(doc));
    }

    private StripeCustomerMapping toDomain(StripeCustomerDocument doc) {
        return new StripeCustomerMapping(doc.getId(), doc.getUserId(), doc.getStripeCustomerId(),
                doc.isActive(), doc.getCreatedAt(), doc.getUpdatedAt(), doc.getDeletedAt());
    }
}
