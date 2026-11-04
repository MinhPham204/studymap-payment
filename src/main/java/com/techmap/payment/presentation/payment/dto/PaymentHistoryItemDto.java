package com.techmap.payment.presentation.payment.dto;

import com.techmap.payment.domain.payment.PaymentOrderType;

import java.time.Instant;

public record PaymentHistoryItemDto(long orderCode, PaymentOrderType orderType, String productCode,
                                    String productName, long amountVnd, String currency,
                                    String status, Instant paidAt) {
}
