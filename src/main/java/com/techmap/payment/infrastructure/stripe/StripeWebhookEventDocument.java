package com.techmap.payment.infrastructure.stripe;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

/** Nhat ky event webhook Stripe da nhan; unique theo event_id de xu ly idempotent. */
@Document(collection = "tbl_stripe_webhook_events")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StripeWebhookEventDocument {
    public static final String PROCESSING = "PROCESSING";
    public static final String PROCESSED = "PROCESSED";
    public static final String FAILED = "FAILED";
    public static final String UNMATCHED = "UNMATCHED";

    @Id
    private String id;

    @Field("event_id")
    private String eventId;

    @Field("event_type")
    private String eventType;

    @Field("object_id")
    private String objectId;

    @Field("status")
    private String status;

    @Field("failure_reason")
    private String failureReason;

    @Field("processed_at")
    private Instant processedAt;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;

    @LastModifiedDate
    @Field("updated_at")
    private Instant updatedAt;
}
