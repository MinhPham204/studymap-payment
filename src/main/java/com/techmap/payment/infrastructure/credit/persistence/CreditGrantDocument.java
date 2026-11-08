package com.techmap.payment.infrastructure.credit.persistence;

import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Document(collection = "tbl_credit_grants")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@CompoundIndexes({
        @CompoundIndex(name = "user_source_expiry_idx", def = "{'user_id': 1, 'source': 1, 'expires_at': 1}")
})
public class CreditGrantDocument {
    @Id
    private String id;

    @Indexed
    @Field("user_id")
    private String userId;

    @Field("source")
    private CreditSource source;

    @Field("original_amount")
    private long originalAmount;

    @Field("remaining_amount")
    private long remainingAmount;

    @Field("starts_at")
    private Instant startsAt;

    @Field("expires_at")
    private Instant expiresAt;

    @Field("period_key")
    private String periodKey;

    @Field("order_id")
    private String orderId;
    private String periodId;

    @Indexed(unique = true)
    @Field("grant_key")
    private String grantKey;

    @Field("status")
    private CreditGrantStatus status;

    @Version
    @Field("version")
    private Long version;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;
}
