package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PeriodValueSnapshot;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class GetPlanUpgradeQuoteService {
    private final PlanCatalogPort catalog;
    private final EntitlementPeriodRepository periods;

    public Quote quote(String userId, String targetPlanCode) {
        Plan target = catalog.getAllPlans().stream().filter(plan -> plan.code().equals(targetPlanCode)
                && plan.planType().isPaid()).findFirst().orElseThrow(() -> new AppException(ErrorCode.INVALID_PLAN));
        Instant now = Instant.now();
        EntitlementPeriodDocument current = periods
                .findTopByUserIdAndStatusAndPlanTypeInAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
                        userId, "ACTIVE", java.util.Arrays.stream(PlanType.values()).filter(PlanType::isPaid).toList(), now, now)
                .orElseThrow(() -> new AppException(ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE,
                        "No active paid billing period is available to calculate upgrade deductions."));
        if (target.amountVnd() <= current.getPriceVnd()) throw new AppException(ErrorCode.INVALID_PLAN);
        if (current.getReservedUpgradeOrderId() != null
                && (current.getReservedUpgradeExpiresAt() == null || current.getReservedUpgradeExpiresAt().isAfter(now)))
            throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        if (current.getCreditReserved() > 0 || current.getUploadReservedBytes() > 0 || current.getRoadmapsReserved() > 0)
            throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        PeriodValueSnapshot value = new PeriodValueSnapshot(current.getPriceVnd(), current.getCashPaidVnd(),
                current.getCarryInVnd(), current.getCreditQuota(), current.getUploadQuotaBytes(),
                current.getRoadmapQuota(), current.getCreditWeightPercent(), current.getUploadWeightPercent(),
                current.getRoadmapWeightPercent(), current.getCreditUsed(), current.getUploadUsedBytes(),
                current.getRoadmapsCreated(), current.getCreditReserved(), current.getUploadReservedBytes(),
                current.getRoadmapsReserved());
        long credit = value.unusedCreditValueVnd();
        long upload = value.unusedUploadValueVnd();
        long roadmap = value.unusedRoadmapValueVnd();
        long discount = Math.min(target.amountVnd(), Math.addExact(Math.addExact(credit, upload), roadmap));
        Instant end = target.periodUnit() == PeriodUnit.YEAR
                ? now.atZone(ZoneOffset.UTC).plus(target.periodCount(), ChronoUnit.YEARS).toInstant()
                : now.atZone(ZoneOffset.UTC).plus(target.periodCount(), ChronoUnit.MONTHS).toInstant();
        return new Quote(current.getPlanCode(), target.code(), target.displayName(), current.getPeriodId(),
                target.amountVnd(), credit, upload, roadmap, discount, Math.max(0, target.amountVnd() - discount), now, end);
    }

    public record Quote(String currentPlanCode, String targetPlanCode, String targetPlanName, String sourcePeriodId,
                        long listPriceVnd, long creditUnusedValueVnd, long uploadUnusedValueVnd,
                        long roadmapUnusedValueVnd, long discountVnd, long payableVnd,
                        Instant newPeriodStart, Instant newPeriodEnd) {}
}
