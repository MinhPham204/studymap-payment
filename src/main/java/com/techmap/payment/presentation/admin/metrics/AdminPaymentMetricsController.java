package com.techmap.payment.presentation.admin.metrics;

import com.techmap.payment.application.admin.metrics.AdminPaymentMetricsService;
import com.techmap.payment.application.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/operations/metrics")
@PreAuthorize("hasAuthority('ADMIN')")
public class AdminPaymentMetricsController {
    private final AdminPaymentMetricsService metricsService;

    @GetMapping
    public ApiResponse<AdminPaymentMetricsService.Metrics> get() {
        return ApiResponse.ok(metricsService.get());
    }
}
