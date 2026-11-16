package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;

import java.util.List;

public record PlanResponseDto(String code, String displayName, PlanType planType,
                              long amountVnd, PeriodUnit periodUnit, int periodCount,
                              long creditsPerPeriod, int storageGb, int maxRoadmaps,
                              List<BillingChannel> paymentChannels) {
}
