package com.techmap.payment.infrastructure.payment.persistence;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Document(collection = "tbl_processed_payment_callbacks")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedPaymentCallbackDocument {
    @Id
    private String id;

    @Indexed(unique = true)
    @Field("callback_identity")
    private String callbackIdentity;

    @Field("payload_hash")
    private String payloadHash;

    @Field("order_code")
    private Long orderCode;

    @Field("provider")
    private String provider;

    @Field("outcome")
    private String outcome;

    @Field("received_at")
    private Instant receivedAt;
}
