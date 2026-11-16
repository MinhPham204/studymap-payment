package com.techmap.payment.infrastructure.subscription.persistence;

import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Document(collection = "tbl_subscriptions")
@CompoundIndex(name = "admin_subscription_user_status_updated_idx",
        def = "{'user_id': 1, 'status': 1, 'updated_at': -1}")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubscriptionDocument {

    @Id
    private String id;

    @Indexed
    @Field("user_id")
    private String userId;

    @Field("provider_customer_id")
    private String providerCustomerId;

    @Field("provider_subscription_id")
    private String providerSubscriptionId;

    @Field("billing_channel")
    private BillingChannel billingChannel;

    @Field("plan_type")
    private PlanType planType;

    @Field("status")
    private SubscriptionStatus status;

    @Field("current_period_start")
    private Instant currentPeriodStart;

    @Field("current_period_end")
    private Instant currentPeriodEnd;

    @Field("cancel_at_period_end")
    @Builder.Default
    private boolean cancelAtPeriodEnd = false;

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
