package com.techmap.payment.infrastructure.credit.persistence;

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

@Document(collection = "tbl_credit_accounts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreditAccountDocument {

    @Id
    private String id;

    @Indexed(unique = true, partialFilter = "{\"is_active\": true}")
    @Field("user_id")
    private String userId;

    @Field("balance")
    @Builder.Default
    private long balance = 0L;

    @Field("lifetime_earned")
    @Builder.Default
    private long lifetimeEarned = 0L;

    @Field("lifetime_spent")
    @Builder.Default
    private long lifetimeSpent = 0L;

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
