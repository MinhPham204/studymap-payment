package com.techmap.payment.application.credit.service;

import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.application.subscription.service.SubscriptionExpiryService;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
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

    public void ensureCurrentPeriod(String userId, Instant now) {
        expiryService.ensureExpiredForUser(userId, now);
        var subscription = subscriptionRepository.findByUserIdAndActiveTrue(userId).orElse(null);
        if (subscription != null && subscription.getPlanType() == PlanType.PRO
                && subscription.getStatus() == SubscriptionStatus.ACTIVE
                && subscription.getCurrentPeriodEnd() != null && subscription.getCurrentPeriodEnd().isAfter(now)) {
            return;
        }

        YearMonth month = YearMonth.from(now.atZone(BUSINESS_ZONE));
        String periodKey = month.toString();
        if (grantRepository.findByUserIdAndSourceAndPeriodKey(userId, CreditSource.FREE, periodKey).stream()
                .findAny().isPresent()) {
            return;
        }
        Instant startsAt = month.atDay(1).atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant expiresAt = month.plusMonths(1).atDay(1).atStartOfDay(BUSINESS_ZONE).toInstant();
        try {
            grantWriter.create(userId, periodKey, startsAt, expiresAt, now);
        } catch (DuplicateKeyException duplicate) {
            // Another request already committed this user/month grant.
            grantRepository.findByGrantKey("FREE:" + userId + ":" + periodKey)
                    .orElseThrow(() -> duplicate);
        }
    }
}
