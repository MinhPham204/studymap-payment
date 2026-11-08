package com.techmap.payment;

import com.techmap.payment.infrastructure.subscription.PlanCatalogAdapter;
import com.techmap.payment.application.admin.audit.AdminPaymentAuditOutboxWriter;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionStore;
import com.techmap.payment.presentation.admin.catalog.AdminPlanCatalogController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@SpringJUnitConfig(AdminPlanCatalogSecurityTest.SecurityTestConfiguration.class)
class AdminPlanCatalogSecurityTest {
    @Autowired AdminPlanCatalogController controller;

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void catalogEndpointsRejectNonAdminAuthority() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "teacher-1", "", java.util.List.of(new SimpleGrantedAuthority("TEACHER"))));

        assertThatThrownBy(controller::getCatalog).isInstanceOf(AccessDeniedException.class);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    @Import(AdminPlanCatalogController.class)
    static class SecurityTestConfiguration {
        @Bean PlanCatalogAdapter planCatalogAdapter() { return mock(PlanCatalogAdapter.class); }
        @Bean PlanCatalogVersionStore planCatalogVersionStore() { return mock(PlanCatalogVersionStore.class); }
        @Bean AdminPaymentAuditOutboxWriter adminPaymentAuditOutboxWriter() { return mock(AdminPaymentAuditOutboxWriter.class); }
    }
}
