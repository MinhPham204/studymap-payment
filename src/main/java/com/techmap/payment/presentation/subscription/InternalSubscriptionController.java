package com.techmap.payment.presentation.subscription;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.subscription.service.GetEffectivePlanLimitsService;
import com.techmap.payment.presentation.subscription.dto.EffectivePlanLimitsDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/internal/subscriptions")
@RequiredArgsConstructor
public class InternalSubscriptionController {
    private final GetEffectivePlanLimitsService effectivePlanLimitsService;

    @GetMapping("/plan-limits-for-user")
    public ResponseEntity<ApiResponse<EffectivePlanLimitsDto>> getPlanLimits(@RequestParam String userId) {
        var limits = effectivePlanLimitsService.getForUser(userId);
        return ResponseEntity.ok(ApiResponse.ok(new EffectivePlanLimitsDto(limits.planType(), limits.planCode(),
                limits.creditsPerPeriod(), Math.toIntExact((limits.uploadBytesPerPeriod() + 1_073_741_823L) / 1_073_741_824L),
                limits.uploadBytesPerPeriod(), limits.maxRoadmaps(), limits.periodId(),
                limits.creditUsed(), limits.uploadUsedBytes(), limits.roadmapsCreated(), limits.periodSnapshot(),
                limits.periodStart(), limits.periodEnd())));
    }
}
