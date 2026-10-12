package com.techmap.payment.application.payment.port.out;

import com.techmap.payment.domain.stripe.ProcessedStripeEvent;

import java.util.Optional;

public interface ProcessedEventPersistencePort {
    boolean existsByEventId(String eventId);
    ProcessedStripeEvent save(ProcessedStripeEvent event);
}
