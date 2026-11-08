package com.techmap.payment.presentation.admin.support.dto;

import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;

import java.time.Instant;

public record AdminSupportSubscriptionDto(String id, String userId, PlanType planType,
                                          SubscriptionStatus status, Instant currentPeriodStart,
                                          Instant currentPeriodEnd, boolean cancelAtPeriodEnd,
                                          boolean active, Instant createdAt, Instant updatedAt) {
    public static AdminSupportSubscriptionDto from(SubscriptionDocument subscription) {
        return new AdminSupportSubscriptionDto(subscription.getId(), subscription.getUserId(),
                subscription.getPlanType(), subscription.getStatus(), subscription.getCurrentPeriodStart(),
                subscription.getCurrentPeriodEnd(), subscription.isCancelAtPeriodEnd(), subscription.isActive(),
                subscription.getCreatedAt(), subscription.getUpdatedAt());
    }
}
