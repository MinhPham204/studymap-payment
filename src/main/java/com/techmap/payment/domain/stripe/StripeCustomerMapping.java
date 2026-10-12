package com.techmap.payment.domain.stripe;

import java.time.Instant;

public class StripeCustomerMapping {
    private final String id;
    private final String userId;
    private final String stripeCustomerId;
    private final boolean active;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final Instant deletedAt;

    public StripeCustomerMapping(String id, String userId, String stripeCustomerId,
                                  boolean active, Instant createdAt, Instant updatedAt, Instant deletedAt) {
        this.id = id;
        this.userId = userId;
        this.stripeCustomerId = stripeCustomerId;
        this.active = active;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.deletedAt = deletedAt;
    }

    public String getId() { return id; }
    public String getUserId() { return userId; }
    public String getStripeCustomerId() { return stripeCustomerId; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getDeletedAt() { return deletedAt; }
}
