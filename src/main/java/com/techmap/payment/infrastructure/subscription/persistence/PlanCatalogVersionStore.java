package com.techmap.payment.infrastructure.subscription.persistence;

import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanCatalogSnapshot;
import com.techmap.payment.domain.subscription.PlanCatalogHistoryEntry;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.PlanCatalogProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.HashSet;
import java.util.Set;
import java.util.EnumSet;

@Component
@RequiredArgsConstructor
public class PlanCatalogVersionStore {
    private final PlanCatalogStateRepository stateRepository;
    private final PlanCatalogVersionRepository versionRepository;
    private final PlanCatalogProperties properties;
    private final PlanCatalogVersionPublisher publisher;

    public PlanCatalogSnapshot currentOrConfigured() {
        Optional<PlanCatalogStateDocument> state = stateRepository.findById(PlanCatalogStateDocument.ACTIVE_ID);
        if (state.isPresent()) {
            PlanCatalogVersionDocument version = versionRepository.findById(state.get().getVersionId())
                    .orElseThrow(() -> new IllegalStateException("Active catalog version is missing"));
            return toSnapshot(version);
        }
        return configuredSnapshot();
    }

    public List<PlanCatalogHistoryEntry> history() {
        List<PlanCatalogVersionDocument> versions = versionRepository.findAll().stream()
                .sorted((left, right) -> Long.compare(right.getSequence(), left.getSequence())).toList();
        return versions.stream().map(after -> {
            PlanCatalogSnapshot afterSnapshot = toSnapshot(after);
            PlanCatalogSnapshot beforeSnapshot = after.getBeforeSnapshot();
            if (beforeSnapshot == null) {
                beforeSnapshot = versions.stream()
                        .filter(candidate -> candidate.getSequence() == after.getSequence() - 1)
                        .findFirst().map(this::toSnapshot)
                        .orElseGet(this::configuredSnapshot);
            }
            return new PlanCatalogHistoryEntry(beforeSnapshot, afterSnapshot);
        }).toList();
    }

    public PlanCatalogSnapshot publish(long expectedSequence, String actor,
                                       List<Plan> plans, List<CreditPackage> packages) {
        validate(plans, packages, actor);
        try {
            return publisher.publish(expectedSequence, actor, plans, packages, currentOrConfigured());
        } catch (OptimisticLockingFailureException | DuplicateKeyException conflict) {
            throw new CatalogVersionConflictException(currentSequence());
        } catch (TransactionSystemException failure) {
            if (hasMongoConcurrencyConflict(failure)) {
                throw new CatalogVersionConflictException(currentSequence());
            }
            throw failure;
        }
    }

    private boolean hasMongoConcurrencyConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof com.mongodb.MongoException mongoException
                    && (mongoException.getCode() == 11000 || mongoException.getCode() == 112
                    || mongoException.hasErrorLabel("TransientTransactionError"))) {
                return true;
            }
        }
        return false;
    }

    private void validate(List<Plan> plans, List<CreditPackage> packages, String actor) {
        if (actor == null || actor.isBlank() || plans == null || packages == null) {
            throw new CatalogValidationException("Catalog actor and entries are required");
        }
        Set<String> codes = new HashSet<>();
        Set<PlanType> planTypes = new HashSet<>();
        for (Plan plan : plans) {
            if (plan == null || plan.code() == null || plan.code().isBlank() || !codes.add(plan.code())
                    || plan.displayName() == null || plan.displayName().isBlank() || plan.planType() == null
                    || !EnumSet.of(PlanType.FREE, PlanType.PRO, PlanType.PREMIUM).contains(plan.planType())
                    || !planTypes.add(plan.planType())
                    || plan.amountVnd() < 0 || plan.periodUnit() == null || plan.periodCount() < 1
                    || plan.creditsPerPeriod() < 0 || plan.storageGb() < 0 || plan.maxRoadmaps() < -1
                    || (plan.planType() == PlanType.FREE && plan.amountVnd() != 0)
                    || (plan.planType() == PlanType.FREE && (!plan.active() || !plan.visible()))
                    || (plan.planType().isPaid()
                    && (plan.amountVnd() <= 0 || plan.creditsPerPeriod() <= 0))) {
                throw new CatalogValidationException("Plan catalog entry is invalid");
            }
        }
        for (CreditPackage creditPackage : packages) {
            if (creditPackage == null || creditPackage.code() == null || creditPackage.code().isBlank()
                    || !codes.add(creditPackage.code()) || creditPackage.displayName() == null
                    || creditPackage.displayName().isBlank() || creditPackage.amountVnd() <= 0
                    || creditPackage.creditAmount() <= 0) {
                throw new CatalogValidationException("Credit package catalog entry is invalid");
            }
        }
        if (!planTypes.equals(EnumSet.of(PlanType.FREE, PlanType.PRO, PlanType.PREMIUM))) {
            throw new CatalogValidationException("Catalog must define exactly FREE, PRO, and PREMIUM plans");
        }
    }

    public long currentSequence() {
        return stateRepository.findById(PlanCatalogStateDocument.ACTIVE_ID)
                .map(PlanCatalogStateDocument::getSequence).orElse(0L);
    }

    private PlanCatalogSnapshot toSnapshot(PlanCatalogVersionDocument document) {
        return new PlanCatalogSnapshot(document.getSequence(), document.getPublishedAt(), document.getPublishedBy(),
                document.getPlans(), document.getCreditPackages());
    }

    private PlanCatalogSnapshot configuredSnapshot() {
        List<Plan> plans = List.of(properties.getFree(), properties.getPro(), properties.getPremium()).stream()
                .filter(config -> config.getPlanType() != null)
                .map(config -> new Plan(config.getCode(), config.getDisplayName(), config.getPlanType(),
                        config.getAmountVnd(), config.getPeriodUnit(), config.getPeriodCount(),
                        config.getCreditsPerPeriod(), config.getStorageGb(), config.getMaxRoadmaps(),
                        config.isActive(), config.isVisible()))
                .toList();
        List<CreditPackage> packages = properties.getCreditPackages().stream()
                .map(config -> new CreditPackage(config.getCode(), config.getDisplayName(), config.getAmountVnd(),
                        config.getCreditAmount(), config.isActive(), config.isVisible()))
                .toList();
        return new PlanCatalogSnapshot(0, Instant.EPOCH, "configuration", plans, packages);
    }

    public PlanCatalogSnapshot configuredBaseline() {
        return configuredSnapshot();
    }

    public static final class CatalogVersionConflictException extends RuntimeException {
        private final long currentSequence;

        public CatalogVersionConflictException(long currentSequence) {
            super("Catalog changed while it was being edited");
            this.currentSequence = currentSequence;
        }

        public long getCurrentSequence() { return currentSequence; }
    }

    public static final class CatalogValidationException extends IllegalArgumentException {
        public CatalogValidationException(String message) { super(message); }
    }
}
