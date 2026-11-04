package com.techmap.payment.infrastructure.credit.persistence;

import com.techmap.payment.domain.credit.CreditSource;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Document(collection = "tbl_credit_transaction_allocations")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@CompoundIndex(name = "transaction_grant_unique_idx", def = "{'transaction_id': 1, 'grant_id': 1}", unique = true)
@CompoundIndex(name = "grant_created_idx", def = "{'grant_id': 1, 'created_at': -1}")
public class CreditTransactionAllocationDocument {
    @Id
    private String id;

    @Field("transaction_id")
    private String transactionId;

    @Field("grant_id")
    private String grantId;

    @Field("source")
    private CreditSource source;

    @Field("amount")
    private long amount;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;
}
