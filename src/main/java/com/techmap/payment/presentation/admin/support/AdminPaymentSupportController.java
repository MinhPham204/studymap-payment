package com.techmap.payment.presentation.admin.support;

import com.techmap.payment.application.admin.support.AdminPaymentSupportReadService;
import com.techmap.payment.application.admin.support.AdminPaymentSupportCaseService;
import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.domain.payment.SupportCaseOutcome;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportCaseDto;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportCreditLedgerDto;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportOrderDto;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportPaymentDto;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportSubscriptionDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/payment-support")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('ADMIN')")
@Tag(name = "Admin payment support", description = "Read-only payment and credit investigation")
public class AdminPaymentSupportController {
    private final AdminPaymentSupportReadService supportReadService;
    private final AdminPaymentSupportCaseService supportCaseService;

    public record CaseCommand(@NotBlank @Size(max = 100) String requestId) {}
    public record CaseNoteCommand(@NotBlank @Size(max = 100) String requestId,
                                  @NotBlank @Size(max = 1000) String note) {}
    public record CaseOutcomeCommand(@NotBlank @Size(max = 100) String requestId,
                                     @NotNull SupportCaseOutcome outcome) {}

    @GetMapping("/cases/{orderCode}")
    @Operation(summary = "Get a support case and its audit history")
    public ResponseEntity<ApiResponse<AdminSupportCaseDto>> supportCase(@PathVariable long orderCode) {
        return ResponseEntity.ok(ApiResponse.ok(supportCaseService.find(orderCode)));
    }

    @PostMapping("/cases/{orderCode}/claim")
    @Operation(summary = "Atomically claim a support case for the authenticated admin")
    public ResponseEntity<ApiResponse<AdminSupportCaseDto>> claimCase(
            @PathVariable long orderCode, Authentication authentication, @Valid @RequestBody CaseCommand command) {
        return ResponseEntity.ok(ApiResponse.ok(
                supportCaseService.claim(orderCode, authentication.getName(), command.requestId())));
    }

    @PostMapping("/cases/{orderCode}/notes")
    @Operation(summary = "Append an idempotent investigation note to the assigned case")
    public ResponseEntity<ApiResponse<AdminSupportCaseDto>> addCaseNote(
            @PathVariable long orderCode, Authentication authentication,
            @Valid @RequestBody CaseNoteCommand command) {
        return ResponseEntity.ok(ApiResponse.ok(supportCaseService.addNote(orderCode, authentication.getName(),
                command.requestId(), command.note())));
    }

    @PatchMapping("/cases/{orderCode}/outcome")
    @Operation(summary = "Record a support outcome without changing financial records")
    public ResponseEntity<ApiResponse<AdminSupportCaseDto>> setCaseOutcome(
            @PathVariable long orderCode, Authentication authentication,
            @Valid @RequestBody CaseOutcomeCommand command) {
        return ResponseEntity.ok(ApiResponse.ok(supportCaseService.setOutcome(orderCode,
                authentication.getName(), command.requestId(), command.outcome())));
    }

    @GetMapping("/orders")
    @Operation(summary = "Search paginated payment orders and related payment status")
    public ResponseEntity<ApiResponse<Page<AdminSupportOrderDto>>> orders(
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) Long orderCode,
            @RequestParam(required = false) PaymentOrderStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.ok(supportReadService.findOrders(userId, orderCode, status, page, size)));
    }

    @GetMapping("/payments")
    @Operation(summary = "Search paginated payment records and their order review state")
    public ResponseEntity<ApiResponse<Page<AdminSupportPaymentDto>>> payments(
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) Long orderCode,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.ok(supportReadService.findPayments(userId, orderCode, status, page, size)));
    }

    @GetMapping("/subscriptions")
    @Operation(summary = "Search paginated subscription records without provider secrets")
    public ResponseEntity<ApiResponse<Page<AdminSupportSubscriptionDto>>> subscriptions(
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) SubscriptionStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.ok(
                supportReadService.findSubscriptions(userId, status, page, size)));
    }

    @GetMapping("/credit-ledger")
    @Operation(summary = "Search a user's paginated credit ledger and linked payment order")
    public ResponseEntity<ApiResponse<Page<AdminSupportCreditLedgerDto>>> creditLedger(
            @RequestParam String userId,
            @RequestParam(required = false) Long orderCode,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.ok(
                supportReadService.findCreditLedger(userId, orderCode, type, page, size)));
    }
}
