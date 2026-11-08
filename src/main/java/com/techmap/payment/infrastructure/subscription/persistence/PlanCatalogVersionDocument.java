package com.techmap.payment.infrastructure.subscription.persistence;

import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;
import java.util.List;

@Document("payment_catalog_versions")
@CompoundIndex(name = "catalog_sequence_unique_idx", def = "{'sequence': 1}", unique = true)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlanCatalogVersionDocument {
    @Id
    private String id;
    @Field("sequence")
    private long sequence;
    @Field("published_at")
    private Instant publishedAt;
    @Field("published_by")
    private String publishedBy;
    @Field("plans")
    private List<Plan> plans;
    @Field("credit_packages")
    private List<CreditPackage> creditPackages;
    @Field("before_snapshot")
    private PlanCatalogSnapshot beforeSnapshot;
}
