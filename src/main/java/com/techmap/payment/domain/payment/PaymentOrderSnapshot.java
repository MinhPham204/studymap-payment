package com.techmap.payment.domain.payment;

import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;

public record PaymentOrderSnapshot(String productCode, String displayName, long amountVnd,
                                   String currency, PlanType planType, long creditAmount,
                                   PeriodUnit periodUnit, int periodCount, int storageGb, int maxRoadmaps,
                                   long listPriceVnd, String sourcePeriodId, long carryInVnd, long discountVnd) {
    public PaymentOrderSnapshot(String productCode, String displayName, long amountVnd,
                                String currency, PlanType planType, long creditAmount,
                                PeriodUnit periodUnit, int periodCount, int storageGb, int maxRoadmaps) {
        this(productCode, displayName, amountVnd, currency, planType, creditAmount, periodUnit, periodCount,
                storageGb, maxRoadmaps, amountVnd, null, 0, 0);
    }
    public PaymentOrderSnapshot(String productCode, String displayName, long amountVnd,
                                String currency, PlanType planType, long creditAmount,
                                PeriodUnit periodUnit, int periodCount, int storageGb) {
        this(productCode, displayName, amountVnd, currency, planType, creditAmount,
                periodUnit, periodCount, storageGb, 0, amountVnd, null, 0, 0);
    }
}
