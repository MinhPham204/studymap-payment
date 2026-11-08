package com.techmap.payment.domain.subscription;

public record PlanCatalogHistoryEntry(PlanCatalogSnapshot before, PlanCatalogSnapshot after) {
}
