package com.techmap.payment.presentation.subscription;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.subscription.service.EntitlementUsageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/internal/subscriptions/periods/{periodId}/usage")
@RequiredArgsConstructor
public class InternalEntitlementUsageController {
    private final EntitlementUsageService usageService;

    public record MutationRequest(String userId, String resource, String operationId, long amount) {}

    @PostMapping("/reserve")
    public ResponseEntity<ApiResponse<Void>> reserve(@PathVariable String periodId, @RequestBody MutationRequest request) {
        usageService.reserve(request.userId(), periodId, request.resource(), request.operationId(), request.amount());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    @PostMapping("/commit")
    public ResponseEntity<ApiResponse<Void>> commit(@PathVariable String periodId, @RequestBody MutationRequest request) {
        usageService.commit(request.userId(), periodId, request.resource(), request.operationId());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    @PostMapping("/release")
    public ResponseEntity<ApiResponse<Void>> release(@PathVariable String periodId, @RequestBody MutationRequest request) {
        usageService.release(request.userId(), periodId, request.resource(), request.operationId());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }
}
