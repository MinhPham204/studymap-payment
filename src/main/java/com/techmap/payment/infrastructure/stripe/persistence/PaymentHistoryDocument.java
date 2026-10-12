package com.techmap.payment.infrastructure.stripe.persistence;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Document(collection = "tbl_payment_history")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentHistoryDocument {

    @Id
    private String id;

    @Indexed
    @Field("user_id")
    private String userId;

    @Field("stripe_payment_id")
    private String stripePaymentId;

    @Field("amount")
    private long amount;

    @Field("currency")
    private String currency;

    @Field("status")
    private String status;

    @Field("payment_method")
    private String paymentMethod;

    @Field("description")
    private String description;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;

    @LastModifiedDate
    @Field("updated_at")
    private Instant updatedAt;
}
