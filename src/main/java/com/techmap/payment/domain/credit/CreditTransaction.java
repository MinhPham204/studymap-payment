package com.techmap.payment.domain.credit;

import com.techmap.payment.domain.common.SoftDeletable;

import java.time.Instant;

public class CreditTransaction implements SoftDeletable {
    private final String id;
    private final String accountId;
    private final TransactionType type;
    private final long amount;
    private final FeatureType featureType;
    private final String description;
    private final String referenceId;
    private final boolean active;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final Instant deletedAt;

    public CreditTransaction(String id, String accountId, TransactionType type, long amount,
                             FeatureType featureType, String description, String referenceId,
                             boolean active, Instant createdAt, Instant updatedAt, Instant deletedAt) {
        this.id = id;
        this.accountId = accountId;
        this.type = type;
        this.amount = amount;
        this.featureType = featureType;
        this.description = description;
        this.referenceId = referenceId;
        this.active = active;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.deletedAt = deletedAt;
    }

    public String getId() { return id; }
    public String getAccountId() { return accountId; }
    public TransactionType getType() { return type; }
    public long getAmount() { return amount; }
    public FeatureType getFeatureType() { return featureType; }
    public String getDescription() { return description; }
    public String getReferenceId() { return referenceId; }
    @Override public boolean isActive() { return active; }
    @Override public Instant getCreatedAt() { return createdAt; }
    @Override public Instant getUpdatedAt() { return updatedAt; }
    @Override public Instant getDeletedAt() { return deletedAt; }
}
