package com.techmap.payment.domain.payment;

import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;

public record PaymentOrderSnapshot(String productCode, String displayName, long amountVnd,
                                   String currency, PlanType planType, long creditAmount,
                                   PeriodUnit periodUnit, int periodCount, int storageGb) {
}
