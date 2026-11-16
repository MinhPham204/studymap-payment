package com.techmap.payment.presentation.subscription;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.subscription.port.in.CancelSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.ChangeSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.BillingPortalUseCase;
import com.techmap.payment.application.subscription.port.in.CreateSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.ResumeSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.in.GetPlansUseCase;
import com.techmap.payment.application.subscription.service.GetEffectivePlanLimitsService;
import com.techmap.payment.application.subscription.service.GetPlanUpgradeQuoteService;
import com.techmap.payment.application.subscription.service.SubscriptionReminderService;
import com.techmap.payment.presentation.subscription.dto.ChangePlanRequest;
import com.techmap.payment.presentation.subscription.dto.ChangePlanResponseDto;
import com.techmap.payment.presentation.subscription.dto.CheckoutUrlResponseDto;
import com.techmap.payment.presentation.subscription.dto.PlanResponseDto;
import com.techmap.payment.presentation.subscription.dto.PortalUrlResponseDto;
import com.techmap.payment.presentation.subscription.dto.SubscribeRequest;
import com.techmap.payment.presentation.subscription.dto.SubscriptionResponseDto;
import com.techmap.payment.presentation.subscription.dto.SubscriptionWebMapper;
import com.techmap.payment.presentation.subscription.dto.EffectivePlanLimitsDto;
import com.techmap.payment.presentation.subscription.dto.RenewalReminderDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
    private final GetEffectivePlanLimitsService effectivePlanLimitsService;
    private final GetPlanUpgradeQuoteService upgradeQuoteService;
    private final SubscriptionReminderService reminderService;
    private final SubscriptionBillingPort subscriptionBilling;
    private final ResumeSubscriptionUseCase resumeSubscriptionUseCase;
    private final BillingPortalUseCase billingPortalUseCase;

    @GetMapping("/plans")
    public ResponseEntity<ApiResponse<List<PlanResponseDto>>> getPlans() {
        List<PlanResponseDto> plans = getPlansUseCase.getPlans().stream()
                .map(plan -> SubscriptionWebMapper.toDto(plan, subscriptionBilling.isAvailable())).toList();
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
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody SubscribeRequest request) {
        var response = createSubscriptionUseCase.createSubscription(jwt.getSubject(), request.planType(),
                request.paymentChannel(), idempotencyKey);
        return ResponseEntity.ok(ApiResponse.ok(new CheckoutUrlResponseDto(response.checkoutUrl(), response.orderId())));
    }

    @PutMapping("/change")
    public ResponseEntity<ApiResponse<ChangePlanResponseDto>> changePlan(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ChangePlanRequest request) {
        var response = changeSubscriptionUseCase.changeSubscription(jwt.getSubject(), request.planType(),
                idempotencyKey);
        return ResponseEntity.ok(ApiResponse.ok(new ChangePlanResponseDto(response.orderId(), response.status())));
    }

    @PostMapping("/cancel")
    public ResponseEntity<ApiResponse<Void>> cancel(@AuthenticationPrincipal Jwt jwt) {
        cancelSubscriptionUseCase.cancelSubscription(jwt.getSubject());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    @PostMapping("/resume")
    public ResponseEntity<ApiResponse<Void>> resume(@AuthenticationPrincipal Jwt jwt) {
        resumeSubscriptionUseCase.resumeSubscription(jwt.getSubject());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    @PostMapping("/billing-portal")
    public ResponseEntity<ApiResponse<PortalUrlResponseDto>> billingPortal(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(ApiResponse.ok(new PortalUrlResponseDto(
                billingPortalUseCase.createPortalUrl(jwt.getSubject()))));
    }

    @GetMapping("/current/plan-limits")
    public ResponseEntity<ApiResponse<EffectivePlanLimitsDto>> getPlanLimits(@AuthenticationPrincipal Jwt jwt) {
        var limits = effectivePlanLimitsService.getForUser(jwt.getSubject());
        return ResponseEntity.ok(ApiResponse.ok(new EffectivePlanLimitsDto(limits.planType(), limits.planCode(),
                limits.creditsPerPeriod(), Math.toIntExact((limits.uploadBytesPerPeriod() + 1_073_741_823L) / 1_073_741_824L),
                limits.uploadBytesPerPeriod(), limits.maxRoadmaps(), limits.periodId(),
                limits.creditUsed(), limits.uploadUsedBytes(), limits.roadmapsCreated(), limits.periodSnapshot(),
                limits.periodStart(), limits.periodEnd())));
    }

    @GetMapping("/upgrade-quote")
    public ResponseEntity<ApiResponse<GetPlanUpgradeQuoteService.Quote>> getUpgradeQuote(
            @AuthenticationPrincipal Jwt jwt, @RequestParam String planCode) {
        return ResponseEntity.ok(ApiResponse.ok(upgradeQuoteService.quote(jwt.getSubject(), planCode)));
    }

    @GetMapping("/reminder")
    public ResponseEntity<ApiResponse<RenewalReminderDto>> getReminder(@AuthenticationPrincipal Jwt jwt) {
        var reminder = reminderService.getForUser(jwt.getSubject(), java.time.Instant.now());
        return ResponseEntity.ok(ApiResponse.ok(new RenewalReminderDto(reminder.visible(), reminder.status(),
                reminder.expiredPeriodEnd(), reminder.snoozedUntil())));
    }

    @PostMapping("/reminder/snooze")
    public ResponseEntity<ApiResponse<RenewalReminderDto>> snoozeReminder(@AuthenticationPrincipal Jwt jwt) {
        var reminder = reminderService.snooze(jwt.getSubject(), java.time.Instant.now());
        return ResponseEntity.ok(ApiResponse.ok(new RenewalReminderDto(reminder.visible(), reminder.status(),
                reminder.expiredPeriodEnd(), reminder.snoozedUntil())));
    }

    @PostMapping("/reminder/decline")
    public ResponseEntity<ApiResponse<RenewalReminderDto>> declineReminder(@AuthenticationPrincipal Jwt jwt) {
        var reminder = reminderService.decline(jwt.getSubject(), java.time.Instant.now());
        return ResponseEntity.ok(ApiResponse.ok(new RenewalReminderDto(reminder.visible(), reminder.status(),
                reminder.expiredPeriodEnd(), reminder.snoozedUntil())));
    }
}
