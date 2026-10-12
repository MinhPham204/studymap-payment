package com.techmap.payment.infrastructure.stripe.persistence;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

@Document(collection = "tbl_processed_stripe_events")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedStripeEventDocument {

    @Id
    private String id;

    @Indexed(unique = true)
    @Field("event_id")
    private String eventId;

    @Field("event_type")
    private String eventType;

    @Indexed(expireAfterSeconds = 60 * 60 * 24 * 30) // 30 days TTL
    @Field("processed_at")
    private Instant processedAt;
}
