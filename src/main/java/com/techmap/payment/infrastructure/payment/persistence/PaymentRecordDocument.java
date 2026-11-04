package com.techmap.payment.infrastructure.payment.persistence;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Document(collection = "tbl_payments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentRecordDocument {
    @Id
    private String id;

    @Indexed(unique = true)
    @Field("order_id")
    private String orderId;

    @Indexed(unique = true)
    @Field("provider_transaction_id")
    private String providerTransactionId;

    @Field("order_code")
    private Long orderCode;

    @Field("user_id")
    private String userId;

    @Field("provider")
    private String provider;

    @Field("amount_vnd")
    private long amountVnd;

    @Field("currency")
    private String currency;

    @Field("status")
    private String status;

    @Field("payment_link_id")
    private String paymentLinkId;

    @Field("paid_at")
    private Instant paidAt;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;
}
