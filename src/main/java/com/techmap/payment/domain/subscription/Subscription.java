package com.techmap.payment.domain.subscription;

import com.techmap.payment.domain.common.SoftDeletable;

import java.time.Instant;

public class Subscription implements SoftDeletable {
    private final String id;
    private final String userId;
    private final String stripeCustomerId;
    private final String stripeSubscriptionId;
    private final PlanType planType;
    private final SubscriptionStatus status;
    private final Instant currentPeriodStart;
    private final Instant currentPeriodEnd;
    private final boolean cancelAtPeriodEnd;
    private final boolean active;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final Instant deletedAt;

    public Subscription(String id, String userId, String stripeCustomerId,
                        String stripeSubscriptionId, PlanType planType, SubscriptionStatus status,
                        Instant currentPeriodStart, Instant currentPeriodEnd,
                        boolean cancelAtPeriodEnd, boolean active,
                        Instant createdAt, Instant updatedAt, Instant deletedAt) {
        this.id = id;
        this.userId = userId;
        this.stripeCustomerId = stripeCustomerId;
        this.stripeSubscriptionId = stripeSubscriptionId;
        this.planType = planType;
        this.status = status;
        this.currentPeriodStart = currentPeriodStart;
        this.currentPeriodEnd = currentPeriodEnd;
        this.cancelAtPeriodEnd = cancelAtPeriodEnd;
        this.active = active;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.deletedAt = deletedAt;
    }

    public String getId() { return id; }
    public String getUserId() { return userId; }
    public String getStripeCustomerId() { return stripeCustomerId; }
    public String getStripeSubscriptionId() { return stripeSubscriptionId; }
    public PlanType getPlanType() { return planType; }
    public SubscriptionStatus getStatus() { return status; }
    public Instant getCurrentPeriodStart() { return currentPeriodStart; }
    public Instant getCurrentPeriodEnd() { return currentPeriodEnd; }
    public boolean isCancelAtPeriodEnd() { return cancelAtPeriodEnd; }
    @Override public boolean isActive() { return active; }
    @Override public Instant getCreatedAt() { return createdAt; }
    @Override public Instant getUpdatedAt() { return updatedAt; }
    @Override public Instant getDeletedAt() { return deletedAt; }
}
