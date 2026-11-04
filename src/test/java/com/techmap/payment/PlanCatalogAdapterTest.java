package com.techmap.payment;

import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.PlanCatalogAdapter;
import com.techmap.payment.infrastructure.subscription.PlanCatalogProperties;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlanCatalogAdapterTest {
    @Test
    void mapsVndPlanAndVisibleCreditPackagesAndDoesNotExposeEnterprise() {
        PlanCatalogProperties properties = new PlanCatalogProperties();
        properties.setFree(plan("FREE", "Free", PlanType.FREE, 0, 50, true, true));
        properties.setPro(plan("PRO_MONTHLY", "Pro", PlanType.PRO, 99000, 500, true, true));
        properties.setCreditPackages(List.of(creditPackage("CREDIT_100", 5000, 100, true, true),
                creditPackage("HIDDEN", 9000, 200, true, false)));

        PlanCatalogAdapter catalog = new PlanCatalogAdapter(properties);

        assertThat(catalog.getAllPlans()).extracting(plan -> plan.planType())
                .containsExactly(PlanType.FREE, PlanType.PRO);
        assertThat(catalog.getAllPlans()).extracting(plan -> plan.amountVnd())
                .containsExactly(0L, 99000L);
        assertThat(catalog.getCreditPackages()).extracting(item -> item.code())
                .containsExactly("CREDIT_100");
        assertThat(catalog.findByType(PlanType.ENTERPRISE)).isEmpty();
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
