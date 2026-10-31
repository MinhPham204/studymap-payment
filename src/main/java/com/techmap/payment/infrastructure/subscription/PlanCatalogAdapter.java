package com.techmap.payment.infrastructure.subscription;

import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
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
        return List.of(toPlane(properties.getFree()), toPlane(properties.getPro()), toPlane(properties.getEnterprise()));
    }

    @Override
    public Optional<Plan> findByType(PlanType planType) {
        return getAllPlans().stream().filter(p -> p.getPlanType() == planType).findFirst();
    }

    private Plan toPlane(PlanCatalogProperties.PlanConfig config) {
        return new Plan(config.getPlanType(), config.getMonthlyCredits(), config.getStorageGb(),
                config.getAiGenerationsPerMonth(), config.getPriceUsd(), config.getStripePriceId(), config.getMaxRoadmaps());
    }
}
