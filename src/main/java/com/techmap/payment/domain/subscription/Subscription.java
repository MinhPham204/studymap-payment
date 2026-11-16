package com.techmap.payment.domain.subscription;

import com.techmap.payment.domain.common.SoftDeletable;

import java.time.Instant;

public class Subscription implements SoftDeletable {
    private final String id;
    private final String userId;
    private final String providerCustomerId;
    private final String providerSubscriptionId;
    private final PlanType planType;
    private final SubscriptionStatus status;
    private final Instant currentPeriodStart;
    private final Instant currentPeriodEnd;
    private final boolean cancelAtPeriodEnd;
    private final boolean active;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final Instant deletedAt;
    private final BillingChannel billingChannel;

    public Subscription(String id, String userId, String providerCustomerId,
                        String providerSubscriptionId, PlanType planType, SubscriptionStatus status,
                        Instant currentPeriodStart, Instant currentPeriodEnd,
                        boolean cancelAtPeriodEnd, boolean active,
                        Instant createdAt, Instant updatedAt, Instant deletedAt) {
        this(id, userId, providerCustomerId, providerSubscriptionId, planType, status,
                currentPeriodStart, currentPeriodEnd, cancelAtPeriodEnd, active,
                createdAt, updatedAt, deletedAt, null);
    }

    public Subscription(String id, String userId, String providerCustomerId,
                        String providerSubscriptionId, PlanType planType, SubscriptionStatus status,
                        Instant currentPeriodStart, Instant currentPeriodEnd,
                        boolean cancelAtPeriodEnd, boolean active,
                        Instant createdAt, Instant updatedAt, Instant deletedAt,
                        BillingChannel billingChannel) {
        this.billingChannel = billingChannel;
        this.id = id;
        this.userId = userId;
        this.providerCustomerId = providerCustomerId;
        this.providerSubscriptionId = providerSubscriptionId;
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
    /** Kenh quan ly goi; null voi FREE hoac du lieu cu. Dung {@link #effectiveBillingChannel()} khi can quyet dinh. */
    public BillingChannel getBillingChannel() { return billingChannel; }
    /** Goi FREE khong co kenh; goi tra phi cu khong co kenh duoc hieu la PAYOS. */
    public BillingChannel effectiveBillingChannel() {
        if (planType == null || !planType.isPaid()) return null;
        return billingChannel != null ? billingChannel : BillingChannel.PAYOS;
    }
    public String getUserId() { return userId; }
    public String getProviderCustomerId() { return providerCustomerId; }
    public String getProviderSubscriptionId() { return providerSubscriptionId; }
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
