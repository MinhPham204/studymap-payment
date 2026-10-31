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

    // Subscription errors (7010-7019)
    PLAN_LIMITS_UNAVAILABLE(7015, "Plan limits are unavailable", HttpStatus.SERVICE_UNAVAILABLE),
    INVALID_PLAN(7011, "Invalid plan", HttpStatus.BAD_REQUEST),
    ALREADY_SUBSCRIBED(7012, "Already subscribed to this plan", HttpStatus.CONFLICT),
    NO_ACTIVE_SUBSCRIPTION(7013, "No active subscription", HttpStatus.NOT_FOUND),
    SUBSCRIPTION_NOT_FOUND(7014, "Subscription not found", HttpStatus.NOT_FOUND),

    // Stripe errors (7050-7059)
    STRIPE_SIGNATURE_INVALID(7050, "Invalid Stripe webhook signature", HttpStatus.BAD_REQUEST),
    STRIPE_API_ERROR(7051, "Stripe API error", HttpStatus.BAD_GATEWAY),
    STRIPE_CUSTOMER_NOT_FOUND(7052, "Stripe customer mapping not found", HttpStatus.NOT_FOUND),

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
