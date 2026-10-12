package com.techmap.payment.application.payment.port.out;

import com.techmap.payment.domain.stripe.StripeCustomerMapping;

import java.util.Optional;

public interface StripeCustomerPersistencePort {
    Optional<StripeCustomerMapping> findByUserId(String userId);
    StripeCustomerMapping save(StripeCustomerMapping mapping);
}
