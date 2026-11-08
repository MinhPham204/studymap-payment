package com.techmap.payment.presentation.payment.dto;

import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;

import java.time.Instant;

public record PaymentOrderResponseDto(String id, long orderCode, PaymentOrderType orderType,
                                      String productCode, String displayName, long amountVnd,
                                      String currency, PaymentOrderStatus status, String checkoutUrl,
                                      Instant linkExpiresAt, Instant createdAt, long listPriceVnd,
                                      long discountVnd, long carryInVnd, String sourcePeriodId) {
    public static PaymentOrderResponseDto from(PaymentOrder order) {
        return new PaymentOrderResponseDto(order.id(), order.orderCode(), order.orderType(),
                order.productSnapshot().productCode(), order.productSnapshot().displayName(),
                order.productSnapshot().amountVnd(), order.productSnapshot().currency(), order.status(),
                order.checkoutUrl(), order.linkExpiresAt(), order.createdAt(),
                order.productSnapshot().listPriceVnd(), order.productSnapshot().discountVnd(),
                order.productSnapshot().carryInVnd(), order.productSnapshot().sourcePeriodId());
    }
}
