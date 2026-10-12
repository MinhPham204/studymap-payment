package com.techmap.payment.presentation.subscription;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.subscription.port.in.CancelSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.ChangeSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.CreateSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.GetPlansUseCase;
import com.techmap.payment.presentation.subscription.dto.ChangePlanRequest;
import com.techmap.payment.presentation.subscription.dto.CheckoutUrlResponseDto;
import com.techmap.payment.presentation.subscription.dto.PlanResponseDto;
import com.techmap.payment.presentation.subscription.dto.SubscribeRequest;
import com.techmap.payment.presentation.subscription.dto.SubscriptionResponseDto;
import com.techmap.payment.presentation.subscription.dto.SubscriptionWebMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/subscriptions")
@RequiredArgsConstructor
public class SubscriptionController {

    private final GetPlansUseCase getPlansUseCase;
    private final GetCurrentSubscriptionUseCase getCurrentSubscriptionUseCase;
    private final CreateSubscriptionUseCase createSubscriptionUseCase;
    private final ChangeSubscriptionUseCase changeSubscriptionUseCase;
    private final CancelSubscriptionUseCase cancelSubscriptionUseCase;

    @GetMapping("/plans")
    public ResponseEntity<ApiResponse<List<PlanResponseDto>>> getPlans() {
        List<PlanResponseDto> plans = getPlansUseCase.getPlans().stream()
                .map(SubscriptionWebMapper::toDto).toList();
        return ResponseEntity.ok(ApiResponse.ok(plans));
    }

    @GetMapping("/current")
    public ResponseEntity<ApiResponse<SubscriptionResponseDto>> getCurrent(@AuthenticationPrincipal Jwt jwt) {
        SubscriptionResponseDto dto = SubscriptionWebMapper.toDto(
                getCurrentSubscriptionUseCase.getCurrent(jwt.getSubject()));
        return ResponseEntity.ok(ApiResponse.ok(dto));
    }

    @PostMapping("/subscribe")
    public ResponseEntity<ApiResponse<CheckoutUrlResponseDto>> subscribe(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SubscribeRequest request) {
        var response = createSubscriptionUseCase.createSubscription(jwt.getSubject(), request.planType());
        return ResponseEntity.ok(ApiResponse.ok(new CheckoutUrlResponseDto(response.checkoutUrl())));
    }

    @PutMapping("/change")
    public ResponseEntity<ApiResponse<Void>> changePlan(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ChangePlanRequest request) {
        changeSubscriptionUseCase.changeSubscription(jwt.getSubject(), request.planType());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    @PostMapping("/cancel")
    public ResponseEntity<ApiResponse<Void>> cancel(@AuthenticationPrincipal Jwt jwt) {
        cancelSubscriptionUseCase.cancelSubscription(jwt.getSubject());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }
}
