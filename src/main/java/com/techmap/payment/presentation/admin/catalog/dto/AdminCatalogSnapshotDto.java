package com.techmap.payment.presentation.admin.catalog.dto;

import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;

import java.time.Instant;
import java.util.List;

public record AdminCatalogSnapshotDto(long sequence, Instant publishedAt, String publishedBy,
                                      List<AdminPlanDto> plans,
                                      List<AdminCreditPackageDto> creditPackages) {
    public static AdminCatalogSnapshotDto from(PlanCatalogSnapshot snapshot) {
        return new AdminCatalogSnapshotDto(snapshot.sequence(), snapshot.publishedAt(), snapshot.publishedBy(),
                snapshot.plans().stream().map(AdminPlanDto::from).toList(),
                snapshot.creditPackages().stream().map(AdminCreditPackageDto::from).toList());
    }
}
