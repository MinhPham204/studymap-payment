package com.techmap.payment.infrastructure.stripe.persistence;

import com.techmap.payment.application.payment.port.out.ProcessedEventPersistencePort;
import com.techmap.payment.domain.stripe.ProcessedStripeEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ProcessedEventPersistenceAdapter implements ProcessedEventPersistencePort {

    private final ProcessedStripeEventRepository repository;

    @Override
    public boolean existsByEventId(String eventId) {
        return repository.existsByEventId(eventId);
    }

    @Override
    public ProcessedStripeEvent save(ProcessedStripeEvent event) {
        ProcessedStripeEventDocument doc = ProcessedStripeEventDocument.builder()
                .id(event.getId())
                .eventId(event.getEventId())
                .eventType(event.getEventType())
                .processedAt(event.getProcessedAt())
                .build();
        ProcessedStripeEventDocument saved = repository.save(doc);
        return new ProcessedStripeEvent(saved.getId(), saved.getEventId(), saved.getEventType(), saved.getProcessedAt());
    }
}
