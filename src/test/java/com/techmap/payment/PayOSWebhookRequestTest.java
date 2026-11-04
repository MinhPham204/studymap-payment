package com.techmap.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.payment.presentation.payment.dto.PayOSWebhookRequest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PayOSWebhookRequestTest {
    @Test
    void mapsPayOSWebhookJsonNamesWithoutDroppingSignedDataFields() throws Exception {
        String json = """
                {"code":"00","desc":"success","success":true,"signature":"sig",
                 "data":{"orderCode":123,"amount":99000,"description":"MM123",
                 "accountNumber":"123456","reference":"tx-1",
                 "transactionDateTime":"2026-11-04 18:00:00","currency":"VND",
                 "paymentLinkId":"link-1","code":"00","desc":"Success",
                 "counterAccountBankId":"","counterAccountBankName":"",
                 "counterAccountName":"","counterAccountNumber":"",
                 "virtualAccountName":"","virtualAccountNumber":""}}
                """;

        PayOSWebhookRequest request = new ObjectMapper().readValue(json, PayOSWebhookRequest.class);
        var gatewayPayload = request.toGatewayPayload();

        assertThat(request.description()).isEqualTo("success");
        assertThat(gatewayPayload.data().amountVnd()).isEqualTo(99000L);
        assertThat(gatewayPayload.data().description()).isEqualTo("MM123");
        assertThat(gatewayPayload.data().statusDescription()).isEqualTo("Success");
        assertThat(gatewayPayload.data().virtualAccountNumber()).isEmpty();
    }
}
