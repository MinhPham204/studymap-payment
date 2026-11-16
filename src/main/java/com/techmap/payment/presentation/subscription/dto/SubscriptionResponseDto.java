package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;

import java.time.Instant;

public record SubscriptionResponseDto(
        String id,
        String userId,
        PlanType planType,
        SubscriptionStatus status,
        Instant currentPeriodStart,
        Instant currentPeriodEnd,
        boolean cancelAtPeriodEnd,
        BillingChannel billingChannel
) {}
