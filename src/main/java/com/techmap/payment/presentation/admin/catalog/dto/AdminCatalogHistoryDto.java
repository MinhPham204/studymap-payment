package com.techmap.payment.presentation.admin.catalog.dto;

import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;

import java.time.Instant;

public record AdminCatalogHistoryDto(long sequence, Instant publishedAt, String publishedBy,
                                     AdminCatalogSnapshotDto before, AdminCatalogSnapshotDto after) {
    public static AdminCatalogHistoryDto from(PlanCatalogSnapshot before, PlanCatalogSnapshot after) {
        return new AdminCatalogHistoryDto(after.sequence(), after.publishedAt(), after.publishedBy(),
                before == null ? null : AdminCatalogSnapshotDto.from(before),
                AdminCatalogSnapshotDto.from(after));
    }
}
