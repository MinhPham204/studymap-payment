package com.techmap.payment.presentation.credit.dto;

import com.techmap.payment.domain.credit.FeatureType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ConsumeCreditsRequest(
        @NotBlank String userId,
        @NotNull FeatureType featureType,
        @NotNull @Min(1) Long amount,
        @NotBlank String referenceId,
        String description
) {}
