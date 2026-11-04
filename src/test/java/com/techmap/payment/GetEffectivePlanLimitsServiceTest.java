package com.techmap.payment;

import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.service.GetEffectivePlanLimitsService;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.Subscription;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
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

    @Test
    void readsEntitlementsFromTheUsersEffectivePlan() {
        Instant now = Instant.now();
        when(currentSubscription.getCurrent("user-1")).thenReturn(new Subscription("sub-1", "user-1",
                null, null, PlanType.PRO, SubscriptionStatus.ACTIVE, now.minusSeconds(60), now.plusSeconds(3600),
                false, true, now, now, null));
        when(planCatalog.findByType(PlanType.PRO)).thenReturn(Optional.of(new Plan("PRO_MONTHLY", "Pro",
                PlanType.PRO, 99000, PeriodUnit.MONTH, 1, 500, 20, 50, true, true)));

        var limits = new GetEffectivePlanLimitsService(currentSubscription, planCatalog).getForUser("user-1");

        assertThat(limits.planType()).isEqualTo(PlanType.PRO);
        assertThat(limits.planCode()).isEqualTo("PRO_MONTHLY");
        assertThat(limits.creditsPerPeriod()).isEqualTo(500);
        assertThat(limits.storageGb()).isEqualTo(20);
        assertThat(limits.maxRoadmaps()).isEqualTo(50);
    }
}
