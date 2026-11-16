package com.techmap.payment.infrastructure.subscription.persistence;

import com.techmap.payment.domain.subscription.Subscription;

public final class SubscriptionMapper {

    private SubscriptionMapper() {}

    public static Subscription toDomain(SubscriptionDocument doc) {
        return new Subscription(
                doc.getId(), doc.getUserId(), doc.getProviderCustomerId(),
                doc.getProviderSubscriptionId(), doc.getPlanType(), doc.getStatus(),
                doc.getCurrentPeriodStart(), doc.getCurrentPeriodEnd(),
                doc.isCancelAtPeriodEnd(), doc.isActive(),
                doc.getCreatedAt(), doc.getUpdatedAt(), doc.getDeletedAt(), doc.getBillingChannel());
    }

    public static SubscriptionDocument toDocument(Subscription sub) {
        return SubscriptionDocument.builder()
                .id(sub.getId())
                .userId(sub.getUserId())
                .providerCustomerId(sub.getProviderCustomerId())
                .providerSubscriptionId(sub.getProviderSubscriptionId())
                .billingChannel(sub.getBillingChannel())
                .planType(sub.getPlanType())
                .status(sub.getStatus())
                .currentPeriodStart(sub.getCurrentPeriodStart())
                .currentPeriodEnd(sub.getCurrentPeriodEnd())
                .cancelAtPeriodEnd(sub.isCancelAtPeriodEnd())
                .active(sub.isActive())
                .deletedAt(sub.getDeletedAt())
                .build();
    }
}
