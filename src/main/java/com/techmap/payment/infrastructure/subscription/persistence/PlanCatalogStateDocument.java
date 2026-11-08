package com.techmap.payment.infrastructure.subscription.persistence;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Document("payment_catalog_state")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlanCatalogStateDocument {
    public static final String ACTIVE_ID = "active";

    @Id
    private String id;
    @Field("version_id")
    private String versionId;
    @Field("sequence")
    private long sequence;
    @Version
    @Field("version")
    private Long version;
}
