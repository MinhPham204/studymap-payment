package com.techmap.payment.presentation.payment.dto;

import com.techmap.payment.domain.payment.PaymentOrderType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreatePaymentOrderRequest(@NotNull PaymentOrderType orderType,
                                        @NotBlank String productCode) {
}
