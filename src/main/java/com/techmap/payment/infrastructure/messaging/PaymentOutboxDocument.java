package com.techmap.payment.infrastructure.messaging;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;
import java.util.Map;

@Document(collection = "tbl_payment_outbox")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@CompoundIndex(name = "outbox_status_retry_idx", def = "{'status': 1, 'next_attempt_at': 1}")
public class PaymentOutboxDocument {
    @Id
    private String id;

    @Indexed(unique = true)
    @Field("event_id")
    private String eventId;

    @Field("event_type")
    private String eventType;

    @Field("routing_key")
    private String routingKey;

    @Field("aggregate_id")
    private String aggregateId;

    @Field("payload")
    private Map<String, Object> payload;

    @Field("status")
    private String status;

    @Field("attempt_count")
    private int attemptCount;

    @Field("next_attempt_at")
    private Instant nextAttemptAt;

    @Field("sent_at")
    private Instant sentAt;

    @Version
    @Field("version")
    private Long version;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;
}
