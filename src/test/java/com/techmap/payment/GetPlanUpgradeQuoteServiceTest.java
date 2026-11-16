package com.techmap.payment;

import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.service.GetPlanUpgradeQuoteService;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GetPlanUpgradeQuoteServiceTest {
    private final PlanCatalogPort catalog = mock(PlanCatalogPort.class);
    private final EntitlementPeriodRepository periods = mock(EntitlementPeriodRepository.class);
    private final GetPlanUpgradeQuoteService service = new GetPlanUpgradeQuoteService(catalog, periods);

    @Test
    void reportsMissingPaidPeriodAsSubscriptionNotUpgradable() {
        when(catalog.getAllPlans()).thenReturn(List.of(new Plan("PREMIUM_MONTHLY", "Premium", PlanType.PREMIUM,
                180000, PeriodUnit.MONTH, 1, 1200, 100, 200, true, true)));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.quote("user-1", "PREMIUM_MONTHLY"))
                .isInstanceOfSatisfying(com.techmap.payment.application.common.AppException.class, exception -> {
                    assertThat(exception.getErrorCode()).isEqualTo(com.techmap.payment.application.common.ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE);
                    assertThat(exception.getMessage()).contains("No active paid billing period");
                });
        verify(periods, never()).save(any());
    }

    @Test
    void returnsSeparateUsageBasedValuesWithoutMutatingPeriod() {
        Instant now = Instant.now();
        EntitlementPeriodDocument period = EntitlementPeriodDocument.builder().periodId("period-1")
                .userId("user-1").planCode("PRO_MONTHLY").status("ACTIVE")
                .periodStart(now.minusSeconds(10)).periodEnd(now.plusSeconds(1000))
                .priceVnd(99000).cashPaidVnd(99000).carryInVnd(0)
                .creditQuota(500).creditUsed(250).uploadQuotaBytes(20L * 1024).uploadUsedBytes(10L * 1024)
                .roadmapQuota(50).roadmapsCreated(25).creditWeightPercent(50).uploadWeightPercent(30)
                .roadmapWeightPercent(20).creditReserved(0).uploadReservedBytes(0).roadmapsReserved(0).build();
        when(catalog.getAllPlans()).thenReturn(List.of(new Plan("PREMIUM_MONTHLY", "Premium", PlanType.PREMIUM,
                180000, PeriodUnit.MONTH, 1, 1200, 100, 200, true, true)));
        when(periods.findTopByUserIdAndStatusAndPlanTypeInAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
                eq("user-1"), eq("ACTIVE"), anyList(), any(), any())).thenReturn(Optional.of(period));

        var quote = service.quote("user-1", "PREMIUM_MONTHLY");

        assertThat(quote.creditUnusedValueVnd()).isEqualTo(24750);
        assertThat(quote.uploadUnusedValueVnd()).isEqualTo(14850);
        assertThat(quote.roadmapUnusedValueVnd()).isEqualTo(9900);
        assertThat(quote.discountVnd()).isEqualTo(49500);
        assertThat(quote.payableVnd()).isEqualTo(130500);
        assertThat(period.getReservedUpgradeOrderId()).isNull();
        verify(periods, never()).save(any());
    }
}
