package com.techmap.payment.application.subscription.port.out;

import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.CreditPackage;

import java.util.List;
import java.util.Optional;

public interface PlanCatalogPort {
    List<Plan> getAllPlans();
    Optional<Plan> findByType(PlanType planType);
    List<CreditPackage> getCreditPackages();
    Optional<CreditPackage> findCreditPackageByCode(String code);
}
