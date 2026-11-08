package com.techmap.payment.infrastructure.subscription;

import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionStore;
import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Optional;

@Component
public class PlanCatalogAdapter implements PlanCatalogPort {

    private final PlanCatalogProperties properties;
    private final PlanCatalogVersionStore versionStore;

    @Autowired
    public PlanCatalogAdapter(PlanCatalogProperties properties, PlanCatalogVersionStore versionStore) {
        this.properties = properties;
        this.versionStore = versionStore;
    }

    public PlanCatalogAdapter(PlanCatalogProperties properties) {
        this(properties, null);
    }

    @Override
    public List<Plan> getAllPlans() {
        return currentSnapshot().plans().stream()
                .filter(plan -> plan.active() && plan.visible())
                .filter(plan -> plan.planType() == PlanType.FREE || plan.planType() == PlanType.PRO
                        || plan.planType() == PlanType.PREMIUM)
                .toList();
    }

    @Override
    public Optional<Plan> findByType(PlanType planType) {
        return currentSnapshot().plans().stream()
                .filter(plan -> plan.active() && plan.planType() == planType)
                .findFirst();
    }

    @Override
    public List<CreditPackage> getCreditPackages() {
        return currentSnapshot().creditPackages().stream()
                .filter(item -> item.active() && item.visible())
                .toList();
    }

    @Override
    public Optional<CreditPackage> findCreditPackageByCode(String code) {
        return getCreditPackages().stream().filter(item -> item.code().equals(code)).findFirst();
    }

    public PlanCatalogSnapshot currentSnapshot() {
        if (versionStore != null) return versionStore.currentOrConfigured();
        List<Plan> plans = java.util.stream.Stream.of(
                        properties.getFree(), properties.getPro(), properties.getPremium())
                .filter(java.util.Objects::nonNull)
                .map(config -> new Plan(config.getCode(), config.getDisplayName(), config.getPlanType(),
                        config.getAmountVnd(), config.getPeriodUnit(), config.getPeriodCount(),
                        config.getCreditsPerPeriod(), config.getStorageGb(), config.getMaxRoadmaps(),
                        config.isActive(), config.isVisible()))
                .toList();
        List<CreditPackage> packages = properties.getCreditPackages().stream()
                .map(config -> new CreditPackage(config.getCode(), config.getDisplayName(), config.getAmountVnd(),
                        config.getCreditAmount(), config.isActive(), config.isVisible()))
                .toList();
        return new PlanCatalogSnapshot(0, java.time.Instant.EPOCH, "configuration", plans, packages);
    }
}
