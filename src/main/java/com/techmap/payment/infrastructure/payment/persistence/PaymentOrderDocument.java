package com.techmap.payment.infrastructure.payment.persistence;

import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Document(collection = "tbl_payment_orders")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@CompoundIndexes({
        @CompoundIndex(name = "order_status_created_idx", def = "{'status': 1, 'created_at': 1}"),
        @CompoundIndex(name = "admin_user_status_created_idx", def = "{'user_id': 1, 'status': 1, 'created_at': -1}"),
        @CompoundIndex(name = "user_request_key_unique_idx", def = "{'user_id': 1, 'request_key': 1}", unique = true)
})
public class PaymentOrderDocument {
    @Id
    private String id;

    @Indexed(unique = true)
    @Field("order_code")
    private Long orderCode;

    @Indexed
    @Field("user_id")
    private String userId;

    @Field("order_type")
    private PaymentOrderType orderType;

    @Field("product_snapshot")
    private PaymentOrderSnapshot productSnapshot;

    @Field("status")
    private PaymentOrderStatus status;

    @Field("provider")
    private String provider;

    @Field("payment_link_id")
    private String paymentLinkId;

    @Field("checkout_url")
    private String checkoutUrl;

    @Field("link_expires_at")
    private Instant linkExpiresAt;

    @Field("paid_at")
    private Instant paidAt;

    @Field("fulfilled_at")
    private Instant fulfilledAt;

    @Field("review_reason")
    private String reviewReason;

    @Field("request_key")
    private String requestKey;

    @Field("request_fingerprint")
    private String requestFingerprint;

    @Version
    @Field("version")
    private Long version;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;

    @LastModifiedDate
    @Field("updated_at")
    private Instant updatedAt;
}
