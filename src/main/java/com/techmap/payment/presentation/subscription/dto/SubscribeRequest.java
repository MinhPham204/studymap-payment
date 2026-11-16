package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PlanType;
import jakarta.validation.constraints.NotNull;

/** paymentChannel tuy chon: mac dinh STRIPE (the). */
public record SubscribeRequest(@NotNull PlanType planType, BillingChannel paymentChannel) {}
