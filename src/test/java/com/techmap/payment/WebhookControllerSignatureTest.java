package com.techmap.payment;

import com.stripe.model.Event;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.service.StripeWebhookDispatchService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class WebhookControllerSignatureTest {

    @Container
    static MongoDBContainer mongoDBContainer = new MongoDBContainer(
            DockerImageName.parse("mongo:7.0")).withCommand("--replSet", "rs0");

    @Autowired
    MockMvc mockMvc;

    @MockBean
    PaymentGatewayPort paymentGatewayPort;

    @MockBean
    StripeWebhookDispatchService dispatchService;

    @Test
    void invalidSignature_returns400() throws Exception {
        when(paymentGatewayPort.verifyWebhook(any(), anyString()))
                .thenThrow(new AppException(ErrorCode.STRIPE_SIGNATURE_INVALID));

        mockMvc.perform(post("/webhooks/stripe")
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .header("Stripe-Signature", "bad-sig")
                        .content("{}".getBytes()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void validSignature_returns200() throws Exception {
        Event mockEvent = mock(Event.class);
        when(mockEvent.getId()).thenReturn("evt_1");
        when(mockEvent.getType()).thenReturn("checkout.session.completed");
        when(paymentGatewayPort.verifyWebhook(any(), anyString())).thenReturn(mockEvent);

        mockMvc.perform(post("/webhooks/stripe")
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .header("Stripe-Signature", "valid-sig")
                        .content("{}".getBytes()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(true));
    }
}
