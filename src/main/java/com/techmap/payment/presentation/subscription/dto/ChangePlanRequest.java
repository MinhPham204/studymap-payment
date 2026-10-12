package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.domain.subscription.PlanType;
import jakarta.validation.constraints.NotNull;

public record ChangePlanRequest(@NotNull PlanType planType) {}
