package com.techmap.payment;

import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.PlanCatalogAdapter;
import com.techmap.payment.infrastructure.subscription.PlanCatalogProperties;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionStore;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

class PlanCatalogAdapterTest {
    @Test
    void mapsVndPlanAndVisibleCreditPackagesAndDoesNotExposeEnterprise() {
        PlanCatalogProperties properties = new PlanCatalogProperties();
        properties.setFree(plan("FREE", "Free", PlanType.FREE, 0, 50, true, true));
        properties.setPro(plan("PRO_MONTHLY", "Pro", PlanType.PRO, 99000, 500, true, true));
        properties.setPremium(plan("PREMIUM", "Premium", PlanType.PREMIUM, 199000, 1000, true, true));
        properties.setCreditPackages(List.of(creditPackage("CREDIT_100", 5000, 100, true, true),
                creditPackage("HIDDEN", 9000, 200, true, false)));

        PlanCatalogAdapter catalog = new PlanCatalogAdapter(properties);

        assertThat(catalog.getAllPlans()).extracting(plan -> plan.planType())
                .containsExactly(PlanType.FREE, PlanType.PRO, PlanType.PREMIUM);
        assertThat(catalog.getAllPlans()).extracting(plan -> plan.amountVnd())
                .containsExactly(0L, 99000L, 199000L);
        assertThat(catalog.getCreditPackages()).extracting(item -> item.code())
                .containsExactly("CREDIT_100");
        assertThat(catalog.findByType(PlanType.ENTERPRISE)).isEmpty();
    }

    @Test
    void hiddenActivePlanRemainsAvailableForExistingEntitlementLookup() {
        PlanCatalogProperties properties = new PlanCatalogProperties();
        properties.setFree(plan("FREE", "Free", PlanType.FREE, 0, 50, true, true));
        properties.setPro(plan("PRO_MONTHLY", "Pro", PlanType.PRO, 99000, 500, true, false));

        PlanCatalogAdapter catalog = new PlanCatalogAdapter(properties);

        assertThat(catalog.getAllPlans()).extracting(plan -> plan.planType()).containsExactly(PlanType.FREE);
        assertThat(catalog.findByType(PlanType.PRO)).isPresent();
    }

    @Test
    void premiumPlanIsSupportedButNotSoldUntilCatalogActivatesIt() {
        PlanCatalogProperties properties = new PlanCatalogProperties();
        properties.setFree(plan("FREE", "Free", PlanType.FREE, 0, 50, true, true));
        properties.setPro(plan("PRO_MONTHLY", "Pro", PlanType.PRO, 99000, 500, true, true));
        properties.setPremium(plan("PREMIUM", "Premium", PlanType.PREMIUM, 0, 0, false, false));

        PlanCatalogAdapter catalog = new PlanCatalogAdapter(properties);

        assertThat(catalog.getAllPlans()).extracting(Plan::planType)
                .containsExactly(PlanType.FREE, PlanType.PRO);
        assertThat(catalog.findByType(PlanType.PREMIUM)).isEmpty();
    }

    @Test
    void publicReadsUseTheEffectivePersistedVersion() {
        PlanCatalogProperties properties = new PlanCatalogProperties();
        PlanCatalogVersionStore versionStore = Mockito.mock(PlanCatalogVersionStore.class);
        when(versionStore.currentOrConfigured()).thenReturn(new PlanCatalogSnapshot(8,
                java.time.Instant.parse("2026-11-07T00:00:00Z"), "admin-1",
                List.of(new Plan("FREE", "Free", PlanType.FREE, 0, PeriodUnit.MONTH,
                                1, 50, 1, 5, true, true),
                        new Plan("PRO_MONTHLY", "Pro", PlanType.PRO, 120000, PeriodUnit.MONTH,
                                1, 700, 30, 80, true, true),
                        new Plan("PREMIUM", "Premium", PlanType.PREMIUM, 200000, PeriodUnit.MONTH,
                                1, 1500, 100, -1, true, true)),
                List.of(new CreditPackage("CREDIT_100", "100 credits", 12000, 100, true, true))));
        PlanCatalogAdapter catalog = new PlanCatalogAdapter(properties, versionStore);

        assertThat(catalog.getAllPlans()).extracting(plan -> plan.amountVnd()).containsExactly(0L, 120000L, 200000L);
        assertThat(catalog.getCreditPackages()).extracting(item -> item.amountVnd()).containsExactly(12000L);
    }

    @Test
    void rejectsAnActivePaidPlanWithoutARealVndPrice() {
        PlanCatalogProperties.PlanConfig pro = plan("PRO_MONTHLY", "Pro", PlanType.PRO,
                0, 500, true, true);

        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(pro)).isNotEmpty();
        }
    }

    private PlanCatalogProperties.PlanConfig plan(String code, String name, PlanType type,
                                                  long amount, long credits, boolean active, boolean visible) {
        PlanCatalogProperties.PlanConfig config = new PlanCatalogProperties.PlanConfig();
        config.setCode(code);
        config.setDisplayName(name);
        config.setPlanType(type);
        config.setAmountVnd(amount);
        config.setPeriodUnit(PeriodUnit.MONTH);
        config.setPeriodCount(1);
        config.setCreditsPerPeriod(credits);
        config.setStorageGb(type == PlanType.PRO ? 20 : 1);
        config.setMaxRoadmaps(type == PlanType.PRO ? 50 : 5);
        config.setActive(active);
        config.setVisible(visible);
        return config;
    }

    private PlanCatalogProperties.CreditPackageConfig creditPackage(String code, long amount,
                                                                    long credits, boolean active,
                                                                    boolean visible) {
        PlanCatalogProperties.CreditPackageConfig config = new PlanCatalogProperties.CreditPackageConfig();
        config.setCode(code);
        config.setDisplayName(code);
        config.setAmountVnd(amount);
        config.setCreditAmount(credits);
        config.setActive(active);
        config.setVisible(visible);
        return config;
    }
}
