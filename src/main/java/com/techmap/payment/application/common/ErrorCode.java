package com.techmap.payment.application.common;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

@Getter
public enum ErrorCode {
    UNCATEGORIZED_EXCEPTION(9999, "Uncategorized error", HttpStatus.INTERNAL_SERVER_ERROR),
    UNAUTHENTICATED(3001, "Unauthenticated", HttpStatus.UNAUTHORIZED),
    ACCESS_DENIED(3002, "You do not have access to this resource", HttpStatus.FORBIDDEN),
    METHOD_ARGUMENT_NOT_VALID(3003, "Argument not valid", HttpStatus.BAD_REQUEST),
    INVALID_REQUEST(3004, "Invalid request", HttpStatus.BAD_REQUEST),

    // Credit errors (7000-7009)
    CREDIT_ACCOUNT_NOT_FOUND(7000, "Credit account not found", HttpStatus.NOT_FOUND),
    INSUFFICIENT_CREDITS(7001, "Insufficient credits", HttpStatus.PAYMENT_REQUIRED),
    DUPLICATE_TRANSACTION(7002, "Transaction already processed", HttpStatus.CONFLICT),
    IDEMPOTENCY_KEY_CONFLICT(7003, "Idempotency key was already used for a different request", HttpStatus.CONFLICT),
    CREDIT_TRANSACTION_NOT_FOUND(7004, "Credit transaction not found", HttpStatus.NOT_FOUND),
    PAYMENT_ORDER_NOT_FOUND(7053, "Payment order not found", HttpStatus.NOT_FOUND),
    PAYMENT_ORDER_CONFLICT(7054, "Payment order cannot be changed in its current state", HttpStatus.CONFLICT),
    PAYMENT_PROVIDER_ERROR(7055, "Payment provider is temporarily unavailable", HttpStatus.BAD_GATEWAY),
    PAYMENT_SIGNATURE_INVALID(7056, "Invalid payment provider signature", HttpStatus.BAD_REQUEST),
    PAYMENT_FULFILLMENT_CONFLICT(7057, "Payment order requires manual reconciliation", HttpStatus.CONFLICT),
    CATALOG_VERSION_CONFLICT(7060, "Catalog changed while it was being edited", HttpStatus.CONFLICT),
    CATALOG_ENTRY_NOT_FOUND(7061, "Catalog entry not found", HttpStatus.NOT_FOUND),
    CATALOG_INVALID(7062, "Catalog values are invalid", HttpStatus.BAD_REQUEST),
    SUPPORT_CASE_NOT_FOUND(7070, "Support case was not found", HttpStatus.NOT_FOUND),
    SUPPORT_CASE_CONFLICT(7071, "Support case is assigned or changed by another admin", HttpStatus.CONFLICT),

    // Subscription errors (7010-7019)
    PLAN_LIMITS_UNAVAILABLE(7015, "Plan limits are unavailable", HttpStatus.SERVICE_UNAVAILABLE),
    ENTITLEMENT_QUOTA_EXCEEDED(7016, "The entitlement quota has been reached", HttpStatus.PAYMENT_REQUIRED),
    INVALID_PLAN(7011, "Invalid plan", HttpStatus.BAD_REQUEST),
    ALREADY_SUBSCRIBED(7012, "Already subscribed to this plan", HttpStatus.CONFLICT),
    NO_ACTIVE_SUBSCRIPTION(7013, "No active subscription", HttpStatus.NOT_FOUND),
    SUBSCRIPTION_NOT_FOUND(7014, "Subscription not found", HttpStatus.NOT_FOUND),
    RENEWAL_REMINDER_NOT_ACTIVE(7015, "Renewal reminder is no longer active", HttpStatus.CONFLICT),
    BILLING_CHANNEL_CONFLICT(7017, "The plan is already managed through another billing channel", HttpStatus.CONFLICT),
    NO_RECURRING_SUBSCRIPTION(7018, "No auto-renewing card subscription", HttpStatus.NOT_FOUND),
    SUBSCRIPTION_NOT_UPGRADABLE(7019, "The subscription cannot be upgraded right now", HttpStatus.CONFLICT),
    BILLING_CHANNEL_UNAVAILABLE(7020, "The card billing channel is not available", HttpStatus.SERVICE_UNAVAILABLE),
    CARD_PAYMENT_FAILED(7021, "The card payment failed; the plan was not changed", HttpStatus.PAYMENT_REQUIRED),

    // Feature pending (7099)
    FEATURE_PENDING(7099, "This feature is not yet available", HttpStatus.NOT_IMPLEMENTED);

    ErrorCode(int code, String message, HttpStatusCode statusCode) {
        this.code = code;
        this.message = message;
        this.statusCode = statusCode;
    }

    private final int code;
    private final String message;
    private final HttpStatusCode statusCode;
}
