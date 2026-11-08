package com.techmap.payment.presentation.admin.catalog.dto;

import jakarta.validation.constraints.Min;

public record CatalogVisibilityRequestDto(@Min(0) long expectedSequence, boolean visible) {
}
