package com.techmap.payment.infrastructure.subscription.persistence;

import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.PeriodUnit;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "tbl_entitlement_periods")
@CompoundIndex(name = "entitlement_user_status_end_idx", def = "{'user_id': 1, 'status': 1, 'period_end': -1}")
public class EntitlementPeriodDocument {
    @Id private String id;
    @Indexed(unique = true) @Field("period_id") private String periodId;
    @Indexed @Field("user_id") private String userId;
    @Field("subscription_id") private String subscriptionId;
    @Field("source_order_id") private String sourceOrderId;
    @Field("plan_code") private String planCode;
    @Field("plan_type") private PlanType planType;
    @Field("status") private String status;
    @Field("period_start") private Instant periodStart;
    @Field("period_end") private Instant periodEnd;
    @Field("price_vnd") private long priceVnd;
    @Field("cash_paid_vnd") private long cashPaidVnd;
    @Field("carry_in_vnd") private long carryInVnd;
    @Field("credit_quota") private long creditQuota;
    @Field("upload_quota_bytes") private long uploadQuotaBytes;
    @Field("roadmap_quota") private long roadmapQuota;
    @Field("credit_weight_percent") private int creditWeightPercent;
    @Field("upload_weight_percent") private int uploadWeightPercent;
    @Field("roadmap_weight_percent") private int roadmapWeightPercent;
    @Field("credit_used") private long creditUsed;
    @Field("upload_used_bytes") private long uploadUsedBytes;
    @Field("roadmaps_created") private long roadmapsCreated;
    @Field("credit_reserved") private long creditReserved;
    @Field("upload_reserved_bytes") private long uploadReservedBytes;
    @Field("roadmaps_reserved") private long roadmapsReserved;
    @Field("reserved_upgrade_order_id") private String reservedUpgradeOrderId;
    @Field("reserved_upgrade_value_vnd") private long reservedUpgradeValueVnd;
    @Field("reserved_upgrade_expires_at") private Instant reservedUpgradeExpiresAt;
    @Version @Field("version") private Long version;
}
