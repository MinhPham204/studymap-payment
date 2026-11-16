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

/**
 * Anh xa khoa catalog -> id doi tuong Stripe (Product/Price), tao idempotent va cache lai.
 * ref_key: {@code PRODUCT:<planCode>} hoac {@code PRICE:<planCode>:<amountVnd>:<interval>:<count>}.
 */
@Document(collection = "tbl_stripe_catalog_refs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StripeCatalogRefDocument {
    @Id
    private String id;

    @Field("ref_key")
    private String refKey;

    @Field("provider_id")
    private String providerId;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;
}
