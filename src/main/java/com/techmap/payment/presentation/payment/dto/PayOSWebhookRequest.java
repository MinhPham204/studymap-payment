package com.techmap.payment.presentation.payment.dto;

import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record PayOSWebhookRequest(@NotBlank String code,
                                 @NotBlank @JsonProperty("desc") String description,
                                 boolean success,
                                 @NotNull @Valid Data data,
                                 @NotBlank String signature) {
    public PaymentGatewayPort.PaymentWebhookPayload toGatewayPayload() {
        return new PaymentGatewayPort.PaymentWebhookPayload(code, description, success,
                new PaymentGatewayPort.PaymentWebhookData(data.orderCode(), data.amount(), data.description(),
                        data.accountNumber(), data.reference(), data.transactionDateTime(), data.currency(),
                        data.paymentLinkId(), data.code(), data.statusDescription(), data.counterAccountBankId(),
                        data.counterAccountBankName(), data.counterAccountName(), data.counterAccountNumber(),
                        data.virtualAccountName(), data.virtualAccountNumber()), signature);
    }

    public record Data(@Min(1) long orderCode, @Min(1) long amount, @NotBlank String description,
                       @NotBlank String accountNumber, @NotBlank String reference,
                       @NotBlank String transactionDateTime, @NotBlank String currency,
                       @NotBlank String paymentLinkId, @NotBlank String code,
                       @JsonProperty("desc") @NotBlank String statusDescription,
                       String counterAccountBankId, String counterAccountBankName,
                       String counterAccountName, String counterAccountNumber,
                       String virtualAccountName, String virtualAccountNumber) {
    }
}
