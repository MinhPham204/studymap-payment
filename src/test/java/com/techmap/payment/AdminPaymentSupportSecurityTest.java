package com.techmap.payment;

import com.techmap.payment.application.admin.support.AdminPaymentSupportReadService;
import com.techmap.payment.application.admin.support.AdminPaymentSupportCaseService;
import com.techmap.payment.presentation.admin.support.AdminPaymentSupportController;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringJUnitConfig(AdminPaymentSupportSecurityTest.Config.class)
class AdminPaymentSupportSecurityTest {
    @jakarta.annotation.Resource AdminPaymentSupportController controller;
    @jakarta.annotation.Resource AdminPaymentSupportReadService readService;
    @jakarta.annotation.Resource AdminPaymentSupportCaseService caseService;

    @Test
    void nonAdminCannotReadPaymentSupportData() {
        var teacher = new UsernamePasswordAuthenticationToken("teacher-1", "n/a",
                java.util.List.of(new SimpleGrantedAuthority("TEACHER")));
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(teacher);
        SecurityContextHolder.setContext(context);
        try {
            assertThatThrownBy(() -> controller.orders("user-2", null, null, 0, 10))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> controller.claimCase(83001,
                    new UsernamePasswordAuthenticationToken("teacher-1", "n/a", teacher.getAuthorities()),
                    new AdminPaymentSupportController.CaseCommand("request-1")))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(readService, caseService);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean AdminPaymentSupportReadService readService() { return mock(AdminPaymentSupportReadService.class); }
        @Bean AdminPaymentSupportCaseService caseService() { return mock(AdminPaymentSupportCaseService.class); }
        @Bean AdminPaymentSupportController controller(AdminPaymentSupportReadService readService,
                                                         AdminPaymentSupportCaseService caseService) {
            return new AdminPaymentSupportController(readService, caseService);
        }
    }

}
