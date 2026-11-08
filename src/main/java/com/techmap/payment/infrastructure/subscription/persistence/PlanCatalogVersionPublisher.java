package com.techmap.payment.infrastructure.subscription.persistence;

import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;
import com.techmap.payment.application.admin.audit.AdminPaymentAuditOutboxWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class PlanCatalogVersionPublisher {
    private final PlanCatalogStateRepository stateRepository;
    private final PlanCatalogVersionRepository versionRepository;
    private final AdminPaymentAuditOutboxWriter auditOutbox;

    @Transactional
    public PlanCatalogSnapshot publish(long expectedSequence, String actor,
                                       List<Plan> plans, List<CreditPackage> packages,
                                       PlanCatalogSnapshot beforeSnapshot) {
        PlanCatalogStateDocument state = stateRepository.findById(PlanCatalogStateDocument.ACTIVE_ID)
                .orElse(null);
        long currentSequence = state == null ? 0 : state.getSequence();
        if (expectedSequence != currentSequence) {
            throw new PlanCatalogVersionStore.CatalogVersionConflictException(currentSequence);
        }

        long nextSequence = currentSequence + 1;
        Instant now = Instant.now();
        PlanCatalogVersionDocument version = versionRepository.save(PlanCatalogVersionDocument.builder()
                .id(UUID.randomUUID().toString())
                .sequence(nextSequence)
                .publishedAt(now)
                .publishedBy(actor)
                .plans(List.copyOf(plans))
                .creditPackages(List.copyOf(packages))
                .beforeSnapshot(beforeSnapshot)
                .build());
        if (state == null) {
            stateRepository.insert(PlanCatalogStateDocument.builder()
                    .id(PlanCatalogStateDocument.ACTIVE_ID)
                    .versionId(version.getId())
                    .sequence(nextSequence)
                    .build());
        } else {
            state.setVersionId(version.getId());
            state.setSequence(nextSequence);
            stateRepository.save(state);
        }
        PlanCatalogSnapshot after = new PlanCatalogSnapshot(version.getSequence(), version.getPublishedAt(), version.getPublishedBy(),
                version.getPlans(), version.getCreditPackages());
        Map<String, Plan> oldPlans = beforeSnapshot.plans().stream().collect(Collectors.toMap(Plan::code, Function.identity()));
        after.plans().forEach(plan -> {
            Plan before = oldPlans.get(plan.code());
            if (!plan.equals(before)) auditOutbox.write("payment.catalog." + nextSequence + ".plan." + plan.code(),
                    actor, "PLAN", plan.code(), onlyVisibilityChanged(before, plan) ? "CATALOG_VISIBILITY" : "CATALOG_PUBLISH",
                    planAudit(before), planAudit(plan));
        });
        Map<String, CreditPackage> oldPackages = beforeSnapshot.creditPackages().stream()
                .collect(Collectors.toMap(CreditPackage::code, Function.identity()));
        after.creditPackages().forEach(item -> {
            CreditPackage before = oldPackages.get(item.code());
            if (!item.equals(before)) auditOutbox.write("payment.catalog." + nextSequence + ".credit." + item.code(),
                    actor, "CREDIT_PACKAGE", item.code(), onlyVisibilityChanged(before, item) ? "CATALOG_VISIBILITY" : "CATALOG_PUBLISH",
                    packageAudit(before), packageAudit(item));
        });
        return after;
    }

    private Map<String, Object> planAudit(Plan plan) {
        if (plan == null) return Map.of();
        return Map.of("planCode", plan.code(), "displayName", plan.displayName(), "amountVnd", plan.amountVnd(),
                "periodUnit", plan.periodUnit().name(), "periodCount", plan.periodCount(),
                "creditsPerPeriod", plan.creditsPerPeriod(), "storageGb", plan.storageGb(),
                "maxRoadmaps", plan.maxRoadmaps(), "active", plan.active(), "visible", plan.visible());
    }

    private Map<String, Object> packageAudit(CreditPackage item) {
        if (item == null) return Map.of();
        return Map.of("packageCode", item.code(), "displayName", item.displayName(), "amountVnd", item.amountVnd(),
                "creditAmount", item.creditAmount(), "active", item.active(), "visible", item.visible());
    }

    private boolean onlyVisibilityChanged(Plan before, Plan after) {
        return before != null && before.visible() != after.visible()
                && before.code().equals(after.code()) && before.displayName().equals(after.displayName())
                && before.planType() == after.planType() && before.amountVnd() == after.amountVnd()
                && before.periodUnit() == after.periodUnit() && before.periodCount() == after.periodCount()
                && before.creditsPerPeriod() == after.creditsPerPeriod() && before.storageGb() == after.storageGb()
                && before.maxRoadmaps() == after.maxRoadmaps() && before.active() == after.active();
    }

    private boolean onlyVisibilityChanged(CreditPackage before, CreditPackage after) {
        return before != null && before.visible() != after.visible()
                && before.code().equals(after.code()) && before.displayName().equals(after.displayName())
                && before.amountVnd() == after.amountVnd() && before.creditAmount() == after.creditAmount()
                && before.active() == after.active();
    }
}
