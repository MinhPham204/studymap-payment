package com.techmap.payment.infrastructure.credit.persistence;

import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.domain.credit.CreditSource;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Document(collection = "tbl_credit_transactions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@CompoundIndexes({
        @CompoundIndex(name = "account_created_idx", def = "{'account_id': 1, 'created_at': -1}")
})
public class CreditTransactionDocument {

    @Id
    private String id;

    @Field("account_id")
    private String accountId;

    @Field("type")
    private TransactionType type;

    @Field("amount")
    private long amount;

    @Field("feature_type")
    private FeatureType featureType;

    @Field("source")
    private CreditSource source;

    @Field("expires_at")
    private Instant expiresAt;

    @Field("request_fingerprint")
    private String requestFingerprint;

    /** Set only on REFUND rows; the unique sparse index allows a USAGE row to be refunded once. */
    @Indexed(unique = true, sparse = true)
    @Field("refund_of_transaction_id")
    private String refundOfTransactionId;

    @Field("description")
    private String description;

    @Indexed(unique = true, sparse = true, partialFilter = "{\"is_active\": true}")
    @Field("reference_id")
    private String referenceId;

    @Field("is_active")
    @Builder.Default
    private boolean active = true;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;

    @LastModifiedDate
    @Field("updated_at")
    private Instant updatedAt;

    @Field("deleted_at")
    private Instant deletedAt;
}
