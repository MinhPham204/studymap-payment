package com.techmap.payment;

import com.techmap.payment.application.subscription.port.in.BillingPortalUseCase;
import com.techmap.payment.application.subscription.port.in.CancelSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.ResumeSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.ChangeSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.CreateSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.GetPlansUseCase;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.service.GetEffectivePlanLimitsService;
import com.techmap.payment.application.subscription.service.GetPlanUpgradeQuoteService;
import com.techmap.payment.application.subscription.service.SubscriptionReminderService;
import com.techmap.payment.infrastructure.config.PaymentInternalApiKeyFilter;
import com.techmap.payment.infrastructure.config.SecurityConfig;
import com.techmap.payment.presentation.exception.GlobalExceptionHandler;
import com.techmap.payment.presentation.subscription.SubscriptionController;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Endpoint dang ky bang the yeu cau JWT; danh sach goi van cong khai. */
@SpringJUnitWebConfig(SubscribeEndpointSecurityTest.TestConfig.class)
class SubscribeEndpointSecurityTest {
    @Autowired WebApplicationContext context;
    @Autowired CreateSubscriptionUseCase createSubscription;
    @Autowired JwtDecoder jwtDecoder;
    @Autowired GetPlansUseCase getPlans;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    @Test
    void subscribeWithoutTokenIsUnauthorizedAndNeverReachesTheUseCase() throws Exception {
        mvc.perform(post("/api/v1/subscriptions/subscribe").header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"planType\":\"PRO\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(createSubscription);
    }

    @Test
    void subscribeWithAnInvalidTokenIsUnauthorized() throws Exception {
        when(jwtDecoder.decode(anyString())).thenThrow(new BadJwtException("invalid"));
        mvc.perform(post("/api/v1/subscriptions/subscribe").header("Authorization", "Bearer not-a-real-token")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"planType\":\"PRO\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(createSubscription);
    }

    @Test
    void cancelResumeAndBillingPortalRequireAToken() throws Exception {
        mvc.perform(post("/api/v1/subscriptions/cancel")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/subscriptions/resume")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/subscriptions/billing-portal")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/subscriptions/change").header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON).content("{\"planType\":\"PREMIUM\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(context.getBean(ChangeSubscriptionUseCase.class), context.getBean(CancelSubscriptionUseCase.class),
                context.getBean(ResumeSubscriptionUseCase.class), context.getBean(BillingPortalUseCase.class));
    }

    @Test
    void publicPlanListDoesNotRequireAToken() throws Exception {
        when(getPlans.getPlans()).thenReturn(java.util.List.of());
        mvc.perform(get("/api/v1/subscriptions/plans")).andExpect(status().isOk());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({SecurityConfig.class, SubscriptionController.class, GlobalExceptionHandler.class})
    static class TestConfig {
        @Bean PaymentInternalApiKeyFilter paymentInternalApiKeyFilter() { return new PaymentInternalApiKeyFilter(""); }
        @Bean JwtDecoder jwtDecoder() { return mock(JwtDecoder.class); }
        @Bean GetPlansUseCase getPlansUseCase() { return mock(GetPlansUseCase.class); }
        @Bean GetCurrentSubscriptionUseCase getCurrentSubscriptionUseCase() { return mock(GetCurrentSubscriptionUseCase.class); }
        @Bean CreateSubscriptionUseCase createSubscriptionUseCase() { return mock(CreateSubscriptionUseCase.class); }
        @Bean ChangeSubscriptionUseCase changeSubscriptionUseCase() { return mock(ChangeSubscriptionUseCase.class); }
        @Bean CancelSubscriptionUseCase cancelSubscriptionUseCase() { return mock(CancelSubscriptionUseCase.class); }
        @Bean ResumeSubscriptionUseCase resumeSubscriptionUseCase() { return mock(ResumeSubscriptionUseCase.class); }
        @Bean BillingPortalUseCase billingPortalUseCase() { return mock(BillingPortalUseCase.class); }
        @Bean GetEffectivePlanLimitsService getEffectivePlanLimitsService() { return mock(GetEffectivePlanLimitsService.class); }
        @Bean GetPlanUpgradeQuoteService getPlanUpgradeQuoteService() { return mock(GetPlanUpgradeQuoteService.class); }
        @Bean SubscriptionReminderService subscriptionReminderService() { return mock(SubscriptionReminderService.class); }
        @Bean SubscriptionBillingPort subscriptionBillingPort() { return mock(SubscriptionBillingPort.class); }
    }
}
