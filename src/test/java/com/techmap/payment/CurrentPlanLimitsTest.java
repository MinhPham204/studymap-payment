package com.techmap.payment;

import com.techmap.payment.application.common.*;
import com.techmap.payment.application.subscription.port.out.SubscriptionPersistencePort;
import com.techmap.payment.application.subscription.service.*;
import com.techmap.payment.domain.subscription.*;
import com.techmap.payment.infrastructure.subscription.*;
import com.techmap.payment.presentation.subscription.PlanLimitsController;
import com.techmap.payment.presentation.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;

class CurrentPlanLimitsTest {
    final SubscriptionPersistencePort persistence = mock(SubscriptionPersistencePort.class);
    final PlanCatalogProperties config = new PlanCatalogProperties();
    GetCurrentPlanLimitsService service() {
        return new GetCurrentPlanLimitsService(new GetCurrentSubscriptionService(persistence), new PlanCatalogAdapter(config));
    }
    @BeforeEach void setup() {
        configure(config.getFree(), PlanType.FREE, 3, 1);
        configure(config.getPro(), PlanType.PRO, 25, 20);
        configure(config.getEnterprise(), PlanType.ENTERPRISE, -1, 100);
        when(persistence.findActiveByUserId(anyString())).thenReturn(Optional.empty());
    }
    void configure(PlanCatalogProperties.PlanConfig config, PlanType type, Integer max, int gb) {
        config.setPlanType(type); config.setMaxRoadmaps(max); config.setStorageGb(gb);
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void productionCatalogBindsRoadmapLimitsWithoutChangingStorageCreditsOrPrice() {
        var yaml = new org.springframework.beans.factory.config.YamlPropertiesFactoryBean();
        yaml.setResources(new org.springframework.core.io.ClassPathResource("application.yml"));
        var source = new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(yaml.getObject());
        var bound = new org.springframework.boot.context.properties.bind.Binder(source)
                .bind("payment.plans", org.springframework.boot.context.properties.bind.Bindable.of(PlanCatalogProperties.class)).get();
        assertThat(bound.getFree().getMaxRoadmaps()).isEqualTo(3);
        assertThat(bound.getPro().getMaxRoadmaps()).isEqualTo(25);
        assertThat(bound.getEnterprise().getMaxRoadmaps()).isEqualTo(-1);
        assertThat(bound.getPro().getStorageGb()).isEqualTo(20);
        assertThat(bound.getEnterprise().getStorageGb()).isEqualTo(100);
        assertThat(bound.getFree().getMonthlyCredits()).isEqualTo(50);
        assertThat(bound.getPro().getPriceUsd()).isEqualTo(9.99);
    }
    @Test void freeIsSyntheticReadOnlyAndBytesComeFromExistingStorageConfig() {
        var limits = service().getCurrentLimits("teacher");
        assertThat(limits).isEqualTo(new PlanLimits(3, 1L << 30));
        verify(persistence, never()).save(any()); verify(persistence, never()).softDelete(any());
    }
    @Test void proAndEnterpriseResolveActivePlanRatherThanRequestParameters() {
        for (var type : List.of(PlanType.PRO, PlanType.ENTERPRISE)) {
            var subscription = new Subscription("s", "teacher", null, null, type, SubscriptionStatus.ACTIVE,
                    null, null, false, true, null, null, null);
            when(persistence.findActiveByUserId("teacher")).thenReturn(Optional.of(subscription));
            assertThat(service().getCurrentLimits("teacher")).isEqualTo(type == PlanType.PRO
                    ? new PlanLimits(25, 20L << 30) : new PlanLimits(-1, 100L << 30));
        }
        verify(persistence, never()).save(any());
    }
    @Test void usesCatalogOverridesWithoutChangingOldFields() {
        config.getFree().setMaxRoadmaps(7); config.getFree().setStorageGb(4); config.getFree().setMonthlyCredits(50);
        assertThat(service().getCurrentLimits("teacher")).isEqualTo(new PlanLimits(7, 4L << 30));
        assertThat(new PlanCatalogAdapter(config).findByType(PlanType.FREE).orElseThrow().getMonthlyCredits()).isEqualTo(50);
    }
    @Test void missingOrInvalidQuotaIsNotImplicitUnlimited() {
        for (Integer invalid : Arrays.asList(null, -2)) {
            config.getFree().setMaxRoadmaps(invalid);
            assertThatThrownBy(() -> service().getCurrentLimits("teacher")).isInstanceOfSatisfying(AppException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PLAN_LIMITS_UNAVAILABLE));
        }
        config.getFree().setMaxRoadmaps(3); config.getFree().setStorageGb(0);
        assertThatThrownBy(() -> service().getCurrentLimits("teacher")).isInstanceOf(AppException.class);
    }
    @Test void mvcEndpointReturnsDataEnvelopeUsesJwtSubjectAndRejectsNoJwt() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new PlanLimitsController(service()))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
        mvc.perform(get("/api/v1/subscriptions/current/plan-limits")).andExpect(status().isUnauthorized());
        var jwt = Jwt.withTokenValue("fake-unit-token").header("alg", "none").subject("teacher").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        mvc.perform(get("/api/v1/subscriptions/current/plan-limits").param("userId", "other"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(1000))
                .andExpect(jsonPath("$.data.maxRoadmaps").value(3))
                .andExpect(jsonPath("$.data.maxStoragePerRoadmap").value(1073741824L));
        verify(persistence).findActiveByUserId("teacher"); verify(persistence, never()).findActiveByUserId("other");
        verify(persistence, never()).save(any());
    }
}
