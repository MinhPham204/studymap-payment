package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.Subscription;

import java.util.List;

public final class SubscriptionWebMapper {

    private SubscriptionWebMapper() {}

    /** Goi tra phi mua duoc bang PayOS; them kenh the (STRIPE) khi kenh the dang bat. FREE khong co kenh. */
    public static PlanResponseDto toDto(Plan plan, boolean cardChannelAvailable) {
        List<BillingChannel> channels = !plan.planType().isPaid() ? List.of()
                : cardChannelAvailable ? List.of(BillingChannel.PAYOS, BillingChannel.STRIPE)
                : List.of(BillingChannel.PAYOS);
        return new PlanResponseDto(plan.code(), plan.displayName(), plan.planType(), plan.amountVnd(),
                plan.periodUnit(), plan.periodCount(), plan.creditsPerPeriod(), plan.storageGb(), plan.maxRoadmaps(),
                channels);
    }

    public static SubscriptionResponseDto toDto(Subscription sub) {
        return new SubscriptionResponseDto(sub.getId(), sub.getUserId(), sub.getPlanType(),
                sub.getStatus(), sub.getCurrentPeriodStart(), sub.getCurrentPeriodEnd(),
                sub.isCancelAtPeriodEnd(), sub.effectiveBillingChannel());
    }
}
