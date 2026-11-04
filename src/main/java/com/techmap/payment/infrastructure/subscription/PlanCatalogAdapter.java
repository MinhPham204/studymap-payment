package com.techmap.payment.infrastructure.subscription;

import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.CreditPackage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class PlanCatalogAdapter implements PlanCatalogPort {

    private final PlanCatalogProperties properties;

    @Override
    public List<Plan> getAllPlans() {
        return List.of(properties.getFree(), properties.getPro()).stream()
                .filter(config -> config.isActive() && config.isVisible())
                .filter(config -> config.getPlanType() == PlanType.FREE || config.getPlanType() == PlanType.PRO)
                .map(this::toPlan)
                .toList();
    }

    @Override
    public Optional<Plan> findByType(PlanType planType) {
        return getAllPlans().stream().filter(p -> p.planType() == planType).findFirst();
    }

    @Override
    public List<CreditPackage> getCreditPackages() {
        return properties.getCreditPackages().stream()
                .filter(config -> config.isActive() && config.isVisible())
                .map(config -> new CreditPackage(config.getCode(), config.getDisplayName(),
                        config.getAmountVnd(), config.getCreditAmount(), config.isActive(), config.isVisible()))
                .toList();
    }

    @Override
    public Optional<CreditPackage> findCreditPackageByCode(String code) {
        return getCreditPackages().stream().filter(item -> item.code().equals(code)).findFirst();
    }

    private Plan toPlan(PlanCatalogProperties.PlanConfig config) {
        return new Plan(config.getCode(), config.getDisplayName(), config.getPlanType(),
                config.getAmountVnd(), config.getPeriodUnit(), config.getPeriodCount(),
                config.getCreditsPerPeriod(), config.getStorageGb(), config.getMaxRoadmaps(),
                config.isActive(), config.isVisible());
    }
}
