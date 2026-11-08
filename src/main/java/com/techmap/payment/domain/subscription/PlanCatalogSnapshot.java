package com.techmap.payment.domain.subscription;

import java.time.Instant;
import java.util.List;

public record PlanCatalogSnapshot(long sequence, Instant publishedAt, String publishedBy,
                                  List<Plan> plans, List<CreditPackage> creditPackages) {
    public PlanCatalogSnapshot {
        plans = List.copyOf(plans);
        creditPackages = List.copyOf(creditPackages);
    }
}
