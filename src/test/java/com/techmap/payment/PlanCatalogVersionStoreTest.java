package com.techmap.payment;

import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.PlanCatalogProperties;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogStateRepository;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionPublisher;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionRepository;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlanCatalogVersionStoreTest {
    @Mock PlanCatalogStateRepository stateRepository;
    @Mock PlanCatalogVersionRepository versionRepository;
    @Mock PlanCatalogVersionPublisher publisher;
    private final PlanCatalogProperties properties = configuredProperties();
    private PlanCatalogVersionStore store;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        store = new PlanCatalogVersionStore(stateRepository, versionRepository, properties, publisher);
    }

    @Test
    void translatesStaleVersionConflictFromPublisher() {
        when(publisher.publish(eq(1L), eq("admin-1"), eq(plans()), eq(packages()), any()))
                .thenThrow(new PlanCatalogVersionStore.CatalogVersionConflictException(2));

        assertThatThrownBy(() -> store.publish(1, "admin-1", plans(), packages()))
                .isInstanceOf(PlanCatalogVersionStore.CatalogVersionConflictException.class);
        verify(publisher).publish(eq(1L), eq("admin-1"), eq(plans()), eq(packages()), any());
    }

    @Test
    void rejectsInvalidPriceBeforeWriting() {
        List<Plan> invalidPlans = List.of(free(), new Plan("PRO", "Pro", PlanType.PRO, 0,
                PeriodUnit.MONTH, 1, 500, 20, 50, true, true), premium());

        assertThatThrownBy(() -> store.publish(0, "admin-1", invalidPlans, packages()))
                .isInstanceOf(IllegalArgumentException.class);
        verify(publisher, never()).publish(eq(0L), eq("admin-1"), eq(invalidPlans), eq(packages()), any());
    }

    @Test
    void rejectsMissingPremiumAndUnsupportedTierBeforeWriting() {
        assertThatThrownBy(() -> store.publish(0, "admin-1", List.of(free(), pro()), packages()))
                .isInstanceOf(IllegalArgumentException.class);
        List<Plan> unsupported = List.of(free(), pro(), premium(),
                new Plan("ENTERPRISE", "Enterprise", PlanType.ENTERPRISE, 200000,
                        PeriodUnit.MONTH, 1, 1000, 100, -1, true, true));
        assertThatThrownBy(() -> store.publish(0, "admin-1", unsupported, packages()))
                .isInstanceOf(IllegalArgumentException.class);
        verify(publisher, never()).publish(eq(0L), eq("admin-1"), any(), any(), any());
    }

    @Test
    void rejectsFreeThatIsDisabledOrHidden() {
        for (Plan invalidFree : List.of(
                new Plan("FREE", "Free", PlanType.FREE, 0, PeriodUnit.MONTH, 1, 50, 1, 5, false, true),
                new Plan("FREE", "Free", PlanType.FREE, 0, PeriodUnit.MONTH, 1, 50, 1, 5, true, false))) {
            assertThatThrownBy(() -> store.publish(0, "admin-1", List.of(invalidFree, pro(), premium()), packages()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rejectsInvalidCreditAmountBeforeWriting() {
        List<CreditPackage> invalidPackages = List.of(
                new CreditPackage("CREDIT_100", "100 credits", 10000, 0, true, true));

        assertThatThrownBy(() -> store.publish(0, "admin-1", plans(), invalidPackages))
                .isInstanceOf(IllegalArgumentException.class);
        verify(publisher, never()).publish(eq(0L), eq("admin-1"), eq(plans()), eq(invalidPackages), any());
    }

    @Test
    void publishesNextVersionThroughTransactionalPublisher() {
        when(publisher.publish(eq(1L), eq("admin-1"), eq(plans()), eq(packages()), any())).thenReturn(
                new PlanCatalogSnapshot(2, Instant.now(), "admin-1", plans(), packages()));

        var result = store.publish(1, "admin-1", plans(), packages());

        assertThat(result.sequence()).isEqualTo(2);
        assertThat(result.publishedBy()).isEqualTo("admin-1");
        verify(publisher).publish(eq(1L), eq("admin-1"), eq(plans()), eq(packages()), any());
    }

    private List<Plan> plans() {
        return List.of(free(), pro(), premium());
    }

    private Plan pro() { return new Plan("PRO", "Pro", PlanType.PRO, 99000,
            PeriodUnit.MONTH, 1, 500, 20, 50, true, true); }

    private Plan premium() { return new Plan("PREMIUM", "Premium", PlanType.PREMIUM, 199000,
            PeriodUnit.MONTH, 1, 1000, 50, -1, false, false); }

    private Plan free() {
        return new Plan("FREE", "Free", PlanType.FREE, 0,
                PeriodUnit.MONTH, 1, 50, 1, 5, true, true);
    }

    private List<CreditPackage> packages() {
        return List.of(new CreditPackage("CREDIT_100", "100 credits", 10000, 100, true, true));
    }

    private static PlanCatalogProperties configuredProperties() {
        PlanCatalogProperties properties = new PlanCatalogProperties();
        properties.setFree(configuration("FREE", "Free", PlanType.FREE, 0, 50));
        properties.setPro(configuration("PRO", "Pro", PlanType.PRO, 99000, 500));
        properties.setPremium(configuration("PREMIUM", "Premium", PlanType.PREMIUM, 199000, 1000));
        PlanCatalogProperties.CreditPackageConfig creditPackage = new PlanCatalogProperties.CreditPackageConfig();
        creditPackage.setCode("CREDIT_100");
        creditPackage.setDisplayName("100 credits");
        creditPackage.setAmountVnd(10000);
        creditPackage.setCreditAmount(100);
        creditPackage.setActive(true);
        creditPackage.setVisible(true);
        properties.setCreditPackages(List.of(creditPackage));
        return properties;
    }

    private static PlanCatalogProperties.PlanConfig configuration(String code, String name,
                                                                  PlanType type, long amount, long credits) {
        PlanCatalogProperties.PlanConfig plan = new PlanCatalogProperties.PlanConfig();
        plan.setCode(code);
        plan.setDisplayName(name);
        plan.setPlanType(type);
        plan.setAmountVnd(amount);
        plan.setPeriodUnit(PeriodUnit.MONTH);
        plan.setPeriodCount(1);
        plan.setCreditsPerPeriod(credits);
        plan.setStorageGb(type == PlanType.PRO ? 20 : 1);
        plan.setMaxRoadmaps(type == PlanType.PRO ? 50 : 5);
        plan.setActive(true);
        plan.setVisible(true);
        return plan;
    }
}
