package com.techmap.payment.application.credit.service;

import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.application.subscription.service.SubscriptionExpiryService;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.PlanType;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;

@Service
@RequiredArgsConstructor
public class MonthlyFreeCreditService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final CreditGrantRepository grantRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final FreeCreditGrantWriter grantWriter;
    private final SubscriptionExpiryService expiryService;
    private final PlanCatalogPort planCatalogPort;
    private final EntitlementPeriodRepository entitlementPeriodRepository;

    public void ensureCurrentPeriod(String userId, Instant now) {
        expiryService.ensureExpiredForUser(userId, now);
        var subscription = subscriptionRepository.findByUserIdAndActiveTrue(userId).orElse(null);
        if (subscription != null && subscription.getPlanType() != null && subscription.getPlanType().isPaid()
                && subscription.getStatus() == SubscriptionStatus.ACTIVE
                && subscription.getCurrentPeriodEnd() != null && subscription.getCurrentPeriodEnd().isAfter(now)) {
            return;
        }

        YearMonth month = YearMonth.from(now.atZone(BUSINESS_ZONE));
        String periodKey = month.toString();
        Instant startsAt = month.atDay(1).atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant expiresAt = month.plusMonths(1).atDay(1).atStartOfDay(BUSINESS_ZONE).toInstant();
        String periodId = freePeriodId(userId, periodKey);
        var freePlan = planCatalogPort.findByType(PlanType.FREE).orElseThrow();
        if (entitlementPeriodRepository.findByPeriodId(periodId).isEmpty()) {
            try {
                entitlementPeriodRepository.save(
                        EntitlementPeriodDocument.builder().periodId(periodId).userId(userId)
                                .sourceOrderId("FREE:" + userId + ":" + periodKey).planCode(freePlan.code())
                                .planType(PlanType.FREE).status("ACTIVE").periodStart(startsAt).periodEnd(expiresAt)
                                .priceVnd(0).cashPaidVnd(0).carryInVnd(0)
                                .creditQuota(freePlan.creditsPerPeriod())
                                .uploadQuotaBytes(Math.multiplyExact((long) freePlan.storageGb(), 1_073_741_824L))
                                .roadmapQuota(freePlan.maxRoadmaps()).creditWeightPercent(50).uploadWeightPercent(30)
                                .roadmapWeightPercent(20).creditUsed(0).uploadUsedBytes(0).roadmapsCreated(0)
                                .creditReserved(0).uploadReservedBytes(0).roadmapsReserved(0).build());
            } catch (DuplicateKeyException concurrentCreate) {
                // Request khac vua tao cung ky FREE (unique period_id): dung ky do, khong tao ban thu hai.
                entitlementPeriodRepository.findByPeriodId(periodId).orElseThrow(() -> concurrentCreate);
            }
        }
        if (grantRepository.findByUserIdAndSourceAndPeriodKey(userId, CreditSource.FREE, periodKey).stream()
                .findAny().isPresent()) return;
        try {
            grantWriter.create(userId, periodKey, startsAt, expiresAt, now, periodId);
        } catch (DuplicateKeyException duplicate) {
            // Another request already committed this user/month grant.
            grantRepository.findByGrantKey("FREE:" + userId + ":" + periodKey)
                    .orElseThrow(() -> duplicate);
        }
    }

    private String freePeriodId(String userId, String periodKey) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest((userId + ":" + periodKey).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "FREE-" + java.util.HexFormat.of().formatHex(digest, 0, 12);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
