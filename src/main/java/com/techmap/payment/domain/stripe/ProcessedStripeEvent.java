package com.techmap.payment.domain.stripe;

import java.time.Instant;

public class ProcessedStripeEvent {
    private final String id;
    private final String eventId;
    private final String eventType;
    private final Instant processedAt;

    public ProcessedStripeEvent(String id, String eventId, String eventType, Instant processedAt) {
        this.id = id;
        this.eventId = eventId;
        this.eventType = eventType;
        this.processedAt = processedAt;
    }

    public String getId() { return id; }
    public String getEventId() { return eventId; }
    public String getEventType() { return eventType; }
    public Instant getProcessedAt() { return processedAt; }
}
