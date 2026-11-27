package com.techmap.payment.presentation.credit.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefundCreditsRequest(
        @NotBlank String userId,
        @NotBlank @Size(max = 200) String originalReferenceId,
        @NotBlank @Size(max = 200) String refundReferenceId,
        @Size(max = 300) String reason
) {}
