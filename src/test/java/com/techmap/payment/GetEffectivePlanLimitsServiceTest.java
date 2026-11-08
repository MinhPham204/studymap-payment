package com.techmap.payment;

import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.service.GetEffectivePlanLimitsService;
import com.techmap.payment.application.credit.service.MonthlyFreeCreditService;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.Subscription;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GetEffectivePlanLimitsServiceTest {
    @Mock GetCurrentSubscriptionUseCase currentSubscription;
    @Mock PlanCatalogPort planCatalog;
    @Mock EntitlementPeriodRepository periodRepository;
    @Mock MonthlyFreeCreditService monthlyFreeCreditService;

    @Test
    void readsEntitlementsFromTheUsersEffectivePlan() {
        Instant now = Instant.now();
        when(currentSubscription.getCurrent("user-1")).thenReturn(new Subscription("sub-1", "user-1",
                null, null, PlanType.PRO, SubscriptionStatus.ACTIVE, now.minusSeconds(60), now.plusSeconds(3600),
                false, true, now, now, null));
        when(planCatalog.findByType(PlanType.PRO)).thenReturn(Optional.of(new Plan("PRO_MONTHLY", "Pro",
                PlanType.PRO, 99000, PeriodUnit.MONTH, 1, 500, 20, 50, true, true)));
        when(periodRepository.findTopByUserIdAndStatusAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
                org.mockito.ArgumentMatchers.eq("user-1"), org.mockito.ArgumentMatchers.eq("ACTIVE"),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(Optional.empty());

        var limits = new GetEffectivePlanLimitsService(currentSubscription, planCatalog, periodRepository,
                monthlyFreeCreditService).getForUser("user-1");

        assertThat(limits.planType()).isEqualTo(PlanType.PRO);
        assertThat(limits.planCode()).isEqualTo("PRO_MONTHLY");
        assertThat(limits.creditsPerPeriod()).isEqualTo(500);
        assertThat(limits.uploadBytesPerPeriod()).isEqualTo(20L * 1_073_741_824L);
        assertThat(limits.maxRoadmaps()).isEqualTo(50);
    }

    @Test
    void keepsCurrentPeriodSnapshotAfterCatalogBenefitsChange() {
        Instant start = Instant.now().minusSeconds(600);
        Instant end = Instant.now().plusSeconds(3600);
        when(currentSubscription.getCurrent("user-1")).thenReturn(new Subscription("sub-1", "user-1",
                null, null, PlanType.PREMIUM, SubscriptionStatus.ACTIVE, start, end,
                false, true, start, start, null));
        when(planCatalog.findByType(PlanType.PREMIUM)).thenReturn(Optional.of(new Plan("PREMIUM", "Premium",
                PlanType.PREMIUM, 220000, PeriodUnit.MONTH, 1, 2000, 100, -1, true, true)));
        EntitlementPeriodDocument current = EntitlementPeriodDocument.builder().periodId("period-premium")
                .userId("user-1").planCode("PREMIUM").creditQuota(1000).uploadQuotaBytes(40L)
                .roadmapQuota(20).creditUsed(100).uploadUsedBytes(4L).roadmapsCreated(3)
                .periodStart(start).periodEnd(end).status("ACTIVE").build();
        when(periodRepository.findTopByUserIdAndStatusAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
                org.mockito.ArgumentMatchers.eq("user-1"), org.mockito.ArgumentMatchers.eq("ACTIVE"),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(Optional.of(current));

        var limits = new GetEffectivePlanLimitsService(currentSubscription, planCatalog, periodRepository,
                monthlyFreeCreditService).getForUser("user-1");

        assertThat(limits.periodSnapshot()).isTrue();
        assertThat(limits.creditsPerPeriod()).isEqualTo(1000);
        assertThat(limits.uploadBytesPerPeriod()).isEqualTo(40);
        assertThat(limits.maxRoadmaps()).isEqualTo(20);
        assertThat(limits.creditUsed()).isEqualTo(100);
    }
}
