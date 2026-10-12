package com.techmap.payment.domain.stripe;

import java.time.Instant;

public class PaymentHistory {
    private final String id;
    private final String userId;
    private final String stripePaymentId;
    private final long amount;
    private final String currency;
    private final String status;
    private final String paymentMethod;
    private final String description;
    private final Instant createdAt;
    private final Instant updatedAt;

    public PaymentHistory(String id, String userId, String stripePaymentId, long amount,
                          String currency, String status, String paymentMethod,
                          String description, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.userId = userId;
        this.stripePaymentId = stripePaymentId;
        this.amount = amount;
        this.currency = currency;
        this.status = status;
        this.paymentMethod = paymentMethod;
        this.description = description;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public String getId() { return id; }
    public String getUserId() { return userId; }
    public String getStripePaymentId() { return stripePaymentId; }
    public long getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getStatus() { return status; }
    public String getPaymentMethod() { return paymentMethod; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
