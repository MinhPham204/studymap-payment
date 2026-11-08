package com.techmap.payment.presentation.admin.catalog;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.admin.audit.AdminPaymentAuditOutboxWriter;
import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;
import com.techmap.payment.domain.subscription.PlanCatalogHistoryEntry;
import com.techmap.payment.infrastructure.subscription.PlanCatalogAdapter;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionStore;
import com.techmap.payment.presentation.admin.catalog.dto.AdminCatalogHistoryDto;
import com.techmap.payment.presentation.admin.catalog.dto.AdminCatalogSnapshotDto;
import com.techmap.payment.presentation.admin.catalog.dto.CatalogVisibilityRequestDto;
import com.techmap.payment.presentation.admin.catalog.dto.PublishCatalogRequestDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;


@RestController
@RequestMapping("/api/v1/admin/catalog")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('ADMIN')")
@Tag(name = "Admin payment catalog", description = "Versioned catalog administration")
public class AdminPlanCatalogController {
    private final PlanCatalogAdapter catalogAdapter;
    private final PlanCatalogVersionStore versionStore;
    private final AdminPaymentAuditOutboxWriter auditOutbox;

    @GetMapping
    @Operation(summary = "Get the effective catalog for administration")
    public ResponseEntity<ApiResponse<AdminCatalogSnapshotDto>> getCatalog() {
        return ResponseEntity.ok(ApiResponse.ok(AdminCatalogSnapshotDto.from(catalogAdapter.currentSnapshot())));
    }

    @PostMapping("/versions")
    @Operation(summary = "Publish a complete catalog version immediately")
    public ResponseEntity<ApiResponse<AdminCatalogSnapshotDto>> publish(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody PublishCatalogRequestDto request) {
        return publishWithAudit(jwt, () -> versionStore.publish(request.expectedSequence(), jwt.getSubject(),
                request.plans().stream().map(dto -> dto.toDomain()).toList(),
                request.creditPackages().stream().map(dto -> dto.toDomain()).toList()));
    }

    @PatchMapping("/plans/{code}/visibility")
    @Operation(summary = "Publish a catalog version with a plan visibility change")
    public ResponseEntity<ApiResponse<AdminCatalogSnapshotDto>> setPlanVisibility(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String code,
            @Valid @RequestBody CatalogVisibilityRequestDto request) {
        PlanCatalogSnapshot current = catalogAdapter.currentSnapshot();
        List<Plan> plans = current.plans().stream().map(plan -> {
            if (!plan.code().equals(code)) return plan;
            return new Plan(plan.code(), plan.displayName(), plan.planType(), plan.amountVnd(), plan.periodUnit(),
                    plan.periodCount(), plan.creditsPerPeriod(), plan.storageGb(), plan.maxRoadmaps(),
                    plan.active(), request.visible());
        }).toList();
        if (plans.stream().noneMatch(plan -> plan.code().equals(code))) {
            throw new AppException(ErrorCode.CATALOG_ENTRY_NOT_FOUND);
        }
        return publishVisibilityChange(jwt, request.expectedSequence(), plans, current.creditPackages());
    }

    @PatchMapping("/credit-packages/{code}/visibility")
    @Operation(summary = "Publish a catalog version with a credit package visibility change")
    public ResponseEntity<ApiResponse<AdminCatalogSnapshotDto>> setCreditPackageVisibility(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String code,
            @Valid @RequestBody CatalogVisibilityRequestDto request) {
        PlanCatalogSnapshot current = catalogAdapter.currentSnapshot();
        List<CreditPackage> packages = current.creditPackages().stream().map(creditPackage -> {
            if (!creditPackage.code().equals(code)) return creditPackage;
            return new CreditPackage(creditPackage.code(), creditPackage.displayName(), creditPackage.amountVnd(),
                    creditPackage.creditAmount(), creditPackage.active(), request.visible());
        }).toList();
        if (packages.stream().noneMatch(creditPackage -> creditPackage.code().equals(code))) {
            throw new AppException(ErrorCode.CATALOG_ENTRY_NOT_FOUND);
        }
        return publishVisibilityChange(jwt, request.expectedSequence(), current.plans(), packages);
    }

    @GetMapping("/history")
    @Operation(summary = "List catalog versions with before and after snapshots")
    public ResponseEntity<ApiResponse<List<AdminCatalogHistoryDto>>> getHistory() {
        List<PlanCatalogHistoryEntry> history = versionStore.history();
        List<AdminCatalogHistoryDto> rows = history.stream()
                .map(entry -> AdminCatalogHistoryDto.from(entry.before(), entry.after()))
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(rows));
    }

    private ResponseEntity<ApiResponse<AdminCatalogSnapshotDto>> publishVisibilityChange(
            Jwt jwt, long expectedSequence, List<Plan> plans, List<CreditPackage> packages) {
        return publishWithAudit(jwt, () -> versionStore.publish(expectedSequence, jwt.getSubject(), plans, packages));
    }

    private ResponseEntity<ApiResponse<AdminCatalogSnapshotDto>> publishWithAudit(
            Jwt jwt, Supplier<PlanCatalogSnapshot> operation) {
        try {
            return ResponseEntity.ok(ApiResponse.ok(AdminCatalogSnapshotDto.from(operation.get())));
        } catch (RuntimeException failure) {
            String errorCode = failure instanceof AppException appException
                    ? appException.getErrorCode().name() : "CATALOG_OPERATION_FAILED";
            String eventId = "payment.catalog.rejected." + UUID.randomUUID();
            try {
                auditOutbox.write(eventId, jwt.getSubject(), "CATALOG", "catalog", "CATALOG_PUBLISH",
                        Map.of(), Map.of(), failure instanceof AppException ? "REJECTED" : "FAILURE", errorCode);
            } catch (RuntimeException auditFailure) {
                // Keep the catalog error as the primary response if audit persistence is unavailable.
            }
            throw failure;
        }
    }
}
