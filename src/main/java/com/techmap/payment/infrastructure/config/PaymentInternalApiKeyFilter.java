package com.techmap.payment.infrastructure.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class PaymentInternalApiKeyFilter extends OncePerRequestFilter {
    public static final String HEADER_NAME = "X-Internal-Api-Key";
    public static final String INTERNAL_CONSUME_PATH = "/api/v1/internal/credits/consume";
    private static final String INTERNAL_API_PREFIX = "/api/v1/internal/";
    private final String configuredKey;

    public PaymentInternalApiKeyFilter(@Value("${payment.internal.api-key:}") String configuredKey) {
        this.configuredKey = configuredKey;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getServletPath().startsWith(INTERNAL_API_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String suppliedKey = request.getHeader(HEADER_NAME);
        if (configuredKey.isBlank() || suppliedKey == null || suppliedKey.isBlank()
                || !MessageDigest.isEqual(configuredKey.getBytes(StandardCharsets.UTF_8),
                suppliedKey.getBytes(StandardCharsets.UTF_8))) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        chain.doFilter(request, response);
    }
}
