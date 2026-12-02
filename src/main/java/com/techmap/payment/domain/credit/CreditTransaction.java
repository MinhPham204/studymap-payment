package com.techmap.payment.domain.credit;

import com.techmap.payment.domain.common.SoftDeletable;

import java.time.Instant;
import java.util.List;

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
    private final CreditSource source;
    private final Instant expiresAt;
    private final List<CreditAllocation> allocations;
    private final String requestFingerprint;
    private final String refundOfTransactionId;

    public CreditTransaction(String id, String accountId, TransactionType type, long amount,
                             FeatureType featureType, String description, String referenceId,
                             boolean active, Instant createdAt, Instant updatedAt, Instant deletedAt) {
        this(id, accountId, type, amount, featureType, description, referenceId, active,
                createdAt, updatedAt, deletedAt, null, null, List.of(), null);
    }

    public CreditTransaction(String id, String accountId, TransactionType type, long amount,
                             FeatureType featureType, String description, String referenceId,
                             boolean active, Instant createdAt, Instant updatedAt, Instant deletedAt,
                             CreditSource source, Instant expiresAt, List<CreditAllocation> allocations) {
        this(id, accountId, type, amount, featureType, description, referenceId, active,
                createdAt, updatedAt, deletedAt, source, expiresAt, allocations, null);
    }

    public CreditTransaction(String id, String accountId, TransactionType type, long amount,
                             FeatureType featureType, String description, String referenceId,
                             boolean active, Instant createdAt, Instant updatedAt, Instant deletedAt,
                             CreditSource source, Instant expiresAt, List<CreditAllocation> allocations,
                             String requestFingerprint) {
        this(id, accountId, type, amount, featureType, description, referenceId, active,
                createdAt, updatedAt, deletedAt, source, expiresAt, allocations, requestFingerprint, null);
    }

    public CreditTransaction(String id, String accountId, TransactionType type, long amount,
                             FeatureType featureType, String description, String referenceId,
                             boolean active, Instant createdAt, Instant updatedAt, Instant deletedAt,
                             CreditSource source, Instant expiresAt, List<CreditAllocation> allocations,
                             String requestFingerprint, String refundOfTransactionId) {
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
        this.source = source;
        this.expiresAt = expiresAt;
        this.allocations = List.copyOf(allocations);
        this.requestFingerprint = requestFingerprint;
        this.refundOfTransactionId = refundOfTransactionId;
    }

    public String getId() { return id; }
    public String getAccountId() { return accountId; }
    public TransactionType getType() { return type; }
    public long getAmount() { return amount; }
    public FeatureType getFeatureType() { return featureType; }
    public String getDescription() { return description; }
    public String getReferenceId() { return referenceId; }
    public CreditSource getSource() { return source; }
    public Instant getExpiresAt() { return expiresAt; }
    public List<CreditAllocation> getAllocations() { return allocations; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public String getRefundOfTransactionId() { return refundOfTransactionId; }
    public CreditTransaction withAttribution(CreditSource source, Instant expiresAt,
                                             List<CreditAllocation> allocations) {
        return new CreditTransaction(id, accountId, type, amount, featureType, description, referenceId,
                active, createdAt, updatedAt, deletedAt, source, expiresAt, allocations, requestFingerprint, refundOfTransactionId);
    }
    @Override public boolean isActive() { return active; }
    @Override public Instant getCreatedAt() { return createdAt; }
    @Override public Instant getUpdatedAt() { return updatedAt; }
    @Override public Instant getDeletedAt() { return deletedAt; }
}
