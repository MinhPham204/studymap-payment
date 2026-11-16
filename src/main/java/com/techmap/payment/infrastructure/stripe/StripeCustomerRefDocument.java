package com.techmap.payment.infrastructure.stripe;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

/** Anh xa userId -> Stripe customer (mot customer cho moi user). */
@Document(collection = "tbl_stripe_customer_refs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StripeCustomerRefDocument {
    @Id
    private String id;

    @Field("user_id")
    private String userId;

    @Field("customer_id")
    private String customerId;

    @Field("test_clock_id")
    private String testClockId;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;
}
