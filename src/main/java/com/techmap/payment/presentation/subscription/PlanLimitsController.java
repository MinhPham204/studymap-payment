package com.techmap.payment.presentation.subscription;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.in.GetCurrentPlanLimitsUseCase;
import com.techmap.payment.domain.subscription.PlanLimits;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/subscriptions/current/plan-limits")
@RequiredArgsConstructor
public class PlanLimitsController {
    private final GetCurrentPlanLimitsUseCase limits;

    @GetMapping
    public ApiResponse<PlanLimits> current(@AuthenticationPrincipal Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null || jwt.getSubject().isBlank())
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        return ApiResponse.ok(limits.getCurrentLimits(jwt.getSubject()));
    }
}
