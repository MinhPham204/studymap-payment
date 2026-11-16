package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.service.StripeWebhookService;
import com.techmap.payment.infrastructure.config.PaymentInternalApiKeyFilter;
import com.techmap.payment.infrastructure.config.SecurityConfig;
import com.techmap.payment.presentation.exception.GlobalExceptionHandler;
import com.techmap.payment.presentation.payment.StripeWebhookController;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Webhook Stripe la endpoint cong khai (xac thuc bang chu ky): nhan body goc, doi ma loi sang HTTP. */
@SpringJUnitWebConfig(StripeWebhookControllerTest.TestConfig.class)
class StripeWebhookControllerTest {
    @Autowired WebApplicationContext context;
    @Autowired StripeWebhookService webhookService;
    private MockMvc mvc;

    private static final String BODY = "{\"id\":\"evt_1\",\"type\":\"invoice.paid\"}";

    @BeforeEach
    void setUp() {
        reset(webhookService);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    @Test
    void passesTheRawBodyAndSignatureHeaderToTheServiceWithoutAnyBearerToken() throws Exception {
        when(webhookService.process(BODY, "t=1,v1=abc")).thenReturn("PROCESSED");

        mvc.perform(post("/webhooks/stripe").header("Stripe-Signature", "t=1,v1=abc")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(true))
                .andExpect(jsonPath("$.result").value("PROCESSED"));
        verify(webhookService).process(BODY, "t=1,v1=abc");
    }

    @Test
    void missingSignatureHeaderReachesTheServiceAsNullAndIsRejectedThere() throws Exception {
        when(webhookService.process(BODY, null)).thenThrow(new AppException(ErrorCode.PAYMENT_SIGNATURE_INVALID));

        mvc.perform(post("/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.PAYMENT_SIGNATURE_INVALID.getCode()));
    }

    @Test
    void invalidSignatureIsBadRequest() throws Exception {
        when(webhookService.process(any(), any())).thenThrow(new AppException(ErrorCode.PAYMENT_SIGNATURE_INVALID));

        mvc.perform(post("/webhooks/stripe").header("Stripe-Signature", "t=1,v1=bad")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest());
    }

    @Test
    void disabledChannelIsServiceUnavailable() throws Exception {
        when(webhookService.process(any(), any())).thenThrow(new AppException(ErrorCode.BILLING_CHANNEL_UNAVAILABLE));

        mvc.perform(post("/webhooks/stripe").header("Stripe-Signature", "t=1,v1=abc")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void duplicateAndUnmatchedDeliveriesAreStillSuccessfulSoStripeStopsRetrying() throws Exception {
        when(webhookService.process(any(), any())).thenReturn("DUPLICATE").thenReturn("UNMATCHED");

        for (String result : new String[]{"DUPLICATE", "UNMATCHED"}) {
            mvc.perform(post("/webhooks/stripe").header("Stripe-Signature", "t=1,v1=abc")
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(result));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({SecurityConfig.class, StripeWebhookController.class, GlobalExceptionHandler.class})
    static class TestConfig {
        @Bean PaymentInternalApiKeyFilter paymentInternalApiKeyFilter() { return new PaymentInternalApiKeyFilter(""); }
        @Bean JwtDecoder jwtDecoder() { return mock(JwtDecoder.class); }
        @Bean StripeWebhookService stripeWebhookService() { return mock(StripeWebhookService.class); }
    }
}
