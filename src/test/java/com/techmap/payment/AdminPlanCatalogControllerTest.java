package com.techmap.payment;

import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;
import com.techmap.payment.domain.subscription.PlanCatalogHistoryEntry;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.PlanCatalogAdapter;
import com.techmap.payment.application.admin.audit.AdminPaymentAuditOutboxWriter;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionStore;
import com.techmap.payment.presentation.admin.catalog.AdminPlanCatalogController;
import com.techmap.payment.presentation.admin.catalog.dto.AdminCatalogHistoryDto;
import com.techmap.payment.presentation.admin.catalog.dto.CatalogVisibilityRequestDto;
import com.techmap.payment.presentation.admin.catalog.dto.PublishCatalogRequestDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.argThat;

@ExtendWith(MockitoExtension.class)
class AdminPlanCatalogControllerTest {
    @Mock PlanCatalogAdapter catalogAdapter;
    @Mock PlanCatalogVersionStore versionStore;
    @Mock AdminPaymentAuditOutboxWriter auditOutbox;
    private AdminPlanCatalogController controller;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        controller = new AdminPlanCatalogController(catalogAdapter, versionStore, auditOutbox);
    }

    @Test
    void publishUsesAuthenticatedActorAndExpectedSequence() {
        var request = new PublishCatalogRequestDto(4,
                List.of(planDto("FREE", PlanType.FREE, 0, true), planDto("PRO", PlanType.PRO, 99000, true)),
                List.of(packageDto("CREDIT_100", 10000, 100, true)));
        when(versionStore.publish(eq(4L), eq("admin-user"), anyList(), anyList()))
                .thenReturn(snapshot(5, plans(true), packages(true), "admin-user"));

        var response = controller.publish(jwt(), request);

        assertThat(response.getBody().getData().sequence()).isEqualTo(5);
        verify(versionStore).publish(eq(4L), eq("admin-user"), anyList(), anyList());
    }

    @Test
    void hidingPlanPublishesNewVersionAndLeavesItsEntitlementsIntact() {
        PlanCatalogSnapshot current = snapshot(3, plans(true), packages(true), "admin-old");
        when(catalogAdapter.currentSnapshot()).thenReturn(current);
        when(versionStore.publish(eq(3L), eq("admin-user"), anyList(), anyList()))
                .thenAnswer(invocation -> snapshot(4, invocation.getArgument(2), invocation.getArgument(3), "admin-user"));

        var response = controller.setPlanVisibility(jwt(), "PRO",
                new CatalogVisibilityRequestDto(3, false));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Plan>> plansCaptor = ArgumentCaptor.forClass(List.class);
        verify(versionStore).publish(eq(3L), eq("admin-user"), plansCaptor.capture(), anyList());
        Plan hiddenPlan = plansCaptor.getValue().get(1);
        assertThat(hiddenPlan.visible()).isFalse();
        assertThat(hiddenPlan.amountVnd()).isEqualTo(99000);
        assertThat(hiddenPlan.creditsPerPeriod()).isEqualTo(500);
        assertThat(response.getBody().getData().sequence()).isEqualTo(4);
    }

    @Test
    void historyPairsEachPublishedVersionWithPreviousSnapshot() {
        PlanCatalogSnapshot first = snapshot(1, plans(true), packages(true), "admin-one");
        PlanCatalogSnapshot second = snapshot(2, plans(false), packages(true), "admin-two");
        when(versionStore.history()).thenReturn(List.of(
                new PlanCatalogHistoryEntry(first, second),
                new PlanCatalogHistoryEntry(null, first)));

        List<AdminCatalogHistoryDto> history = controller.getHistory().getBody().getData();

        assertThat(history).hasSize(2);
        assertThat(history.getFirst().sequence()).isEqualTo(2);
        assertThat(history.getFirst().before().sequence()).isEqualTo(1);
        assertThat(history.getFirst().after().sequence()).isEqualTo(2);
    }

    private Jwt jwt() {
        return Jwt.withTokenValue("admin-token").header("alg", "none")
                .claim("sub", "admin-user").build();
    }

    private PlanCatalogSnapshot snapshot(long sequence, List<Plan> plans,
                                         List<CreditPackage> packages, String actor) {
        return new PlanCatalogSnapshot(sequence, Instant.parse("2026-11-07T00:00:00Z"), actor, plans, packages);
    }

    private List<Plan> plans(boolean visible) {
        return List.of(new Plan("FREE", "Free", PlanType.FREE, 0, PeriodUnit.MONTH,
                        1, 50, 1, 5, true, true),
                new Plan("PRO", "Pro", PlanType.PRO, 99000, PeriodUnit.MONTH,
                        1, 500, 20, 50, true, visible));
    }

    private List<CreditPackage> packages(boolean visible) {
        return List.of(new CreditPackage("CREDIT_100", "100 credits", 10000, 100, true, visible));
    }

    private com.techmap.payment.presentation.admin.catalog.dto.AdminPlanDto planDto(
            String code, PlanType type, long amount, boolean visible) {
        return new com.techmap.payment.presentation.admin.catalog.dto.AdminPlanDto(code,
                type == PlanType.FREE ? "Free" : "Pro", type, amount, PeriodUnit.MONTH,
                1, type == PlanType.FREE ? 50 : 500, type == PlanType.FREE ? 1 : 20,
                type == PlanType.FREE ? 5 : 50, true, visible);
    }

    private com.techmap.payment.presentation.admin.catalog.dto.AdminCreditPackageDto packageDto(
            String code, long amount, long credits, boolean visible) {
        return new com.techmap.payment.presentation.admin.catalog.dto.AdminCreditPackageDto(
                code, "100 credits", amount, credits, true, visible);
    }
}
