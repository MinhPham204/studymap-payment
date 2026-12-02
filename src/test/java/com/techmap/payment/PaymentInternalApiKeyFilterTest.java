package com.techmap.payment;

import com.techmap.payment.infrastructure.config.PaymentInternalApiKeyFilter;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentInternalApiKeyFilterTest {
    @Test
    void onlyMatchingInternalKeyCanCallConsume() throws ServletException, IOException {
        var filter = new PaymentInternalApiKeyFilter("test-internal-key");
        var request = request();
        request.addHeader(PaymentInternalApiKeyFilter.HEADER_NAME, "test-internal-key");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void missingOrInvalidKeyIsRejectedEvenIfCallerUsesJwt() throws ServletException, IOException {
        var filter = new PaymentInternalApiKeyFilter("test-internal-key");
        var request = request();
        request.addHeader("Authorization", "Bearer user-jwt");
        request.addHeader(PaymentInternalApiKeyFilter.HEADER_NAME, "wrong-key");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void missingConfiguredSecretFailsClosed() throws ServletException, IOException {
        var filter = new PaymentInternalApiKeyFilter("");
        var request = request();
        request.addHeader(PaymentInternalApiKeyFilter.HEADER_NAME, "provided-key");
        var response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void internalPlanLimitEndpointAlsoRequiresTheServiceKey() throws ServletException, IOException {
        var filter = new PaymentInternalApiKeyFilter("test-internal-key");
        var request = new MockHttpServletRequest("GET", "/api/v1/internal/subscriptions/plan-limits-for-user");
        request.setServletPath("/api/v1/internal/subscriptions/plan-limits-for-user");
        request.addHeader("Authorization", "Bearer user-jwt");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void internalCreditBalanceEndpointRequiresTheServiceKey() throws ServletException, IOException {
        var filter = new PaymentInternalApiKeyFilter("test-internal-key");
        var request = new MockHttpServletRequest("GET", "/api/v1/internal/credits/balance");
        request.setServletPath("/api/v1/internal/credits/balance");
        request.addHeader("Authorization", "Bearer user-jwt");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void refundEndpointRequiresTheServiceKeyEvenWithJwt() throws ServletException, IOException {
        var filter = new PaymentInternalApiKeyFilter("test-internal-key");
        var rejected = new MockHttpServletRequest("POST", "/api/v1/internal/credits/refund");
        rejected.setServletPath("/api/v1/internal/credits/refund");
        rejected.addHeader("Authorization", "Bearer user-jwt");
        var rejectedResponse = new MockHttpServletResponse();
        var rejectedChain = new MockFilterChain();
        filter.doFilter(rejected, rejectedResponse, rejectedChain);
        assertThat(rejectedResponse.getStatus()).isEqualTo(401);
        assertThat(rejectedChain.getRequest()).isNull();

        var accepted = new MockHttpServletRequest("POST", "/api/v1/internal/credits/refund");
        accepted.setServletPath("/api/v1/internal/credits/refund");
        accepted.addHeader(PaymentInternalApiKeyFilter.HEADER_NAME, "test-internal-key");
        var acceptedChain = new MockFilterChain();
        filter.doFilter(accepted, new MockHttpServletResponse(), acceptedChain);
        assertThat(acceptedChain.getRequest()).isNotNull();
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST",
                PaymentInternalApiKeyFilter.INTERNAL_CONSUME_PATH);
        request.setServletPath(PaymentInternalApiKeyFilter.INTERNAL_CONSUME_PATH);
        return request;
    }
}
