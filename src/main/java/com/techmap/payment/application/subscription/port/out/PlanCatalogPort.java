package com.techmap.payment.application.subscription.port.out;

import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;

import java.util.List;
import java.util.Optional;

public interface PlanCatalogPort {
    List<Plan> getAllPlans();
    Optional<Plan> findByType(PlanType planType);
}
