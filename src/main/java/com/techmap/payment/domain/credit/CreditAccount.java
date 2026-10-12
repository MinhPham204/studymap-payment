package com.techmap.payment.domain.credit;

import com.techmap.payment.domain.common.SoftDeletable;

import java.time.Instant;

public class CreditAccount implements SoftDeletable {
    private final String id;
    private final String userId;
    private final long balance;
    private final long lifetimeEarned;
    private final long lifetimeSpent;
    private final boolean active;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final Instant deletedAt;

    public CreditAccount(String id, String userId, long balance, long lifetimeEarned,
                         long lifetimeSpent, boolean active, Instant createdAt,
                         Instant updatedAt, Instant deletedAt) {
        this.id = id;
        this.userId = userId;
        this.balance = balance;
        this.lifetimeEarned = lifetimeEarned;
        this.lifetimeSpent = lifetimeSpent;
        this.active = active;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.deletedAt = deletedAt;
    }

    public String getId() { return id; }
    public String getUserId() { return userId; }
    public long getBalance() { return balance; }
    public long getLifetimeEarned() { return lifetimeEarned; }
    public long getLifetimeSpent() { return lifetimeSpent; }
    @Override public boolean isActive() { return active; }
    @Override public Instant getCreatedAt() { return createdAt; }
    @Override public Instant getUpdatedAt() { return updatedAt; }
    @Override public Instant getDeletedAt() { return deletedAt; }
}
