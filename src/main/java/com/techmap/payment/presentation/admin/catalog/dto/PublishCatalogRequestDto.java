package com.techmap.payment.presentation.admin.catalog.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record PublishCatalogRequestDto(
        @Min(0) long expectedSequence,
        @NotEmpty List<@Valid AdminPlanDto> plans,
        @NotNull List<@Valid AdminCreditPackageDto> creditPackages) {
}
