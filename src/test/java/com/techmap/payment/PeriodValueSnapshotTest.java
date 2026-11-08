package com.techmap.payment;

import com.techmap.payment.domain.subscription.PeriodValueSnapshot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PeriodValueSnapshotTest {
    @Test
    void calculatesUpgradeFromUnusedPaidEntitlements() {
        PeriodValueSnapshot pro = new PeriodValueSnapshot(100_000, 100_000, 0,
                500, 5_000, 10, 50, 30, 20,
                450, 4_000, 9, 0, 0, 0);

        assertEquals(13_000, pro.unusedPaidValueVnd());
        assertEquals(187_000, pro.upgradePriceVnd(200_000));
    }

    @Test
    void carriesValueAcrossConsecutiveUpgradesWithoutMintingValue() {
        PeriodValueSnapshot pro = new PeriodValueSnapshot(100_000, 100_000, 0,
                500, 5_000, 10, 50, 30, 20,
                250, 2_000, 2, 0, 0, 0);
        long proCarry = pro.unusedPaidValueVnd();
        assertEquals(59_000, proCarry);
        long premiumCash = pro.upgradePriceVnd(200_000);
        assertEquals(141_000, premiumCash);

        PeriodValueSnapshot premium = new PeriodValueSnapshot(200_000, premiumCash, proCarry,
                2_000, 20_000, 50, 50, 30, 20,
                1_000, 5_000, 10, 0, 0, 0);
        long premiumCarry = premium.unusedPaidValueVnd();
        assertEquals(127_000, premiumCarry);
        long nextCash = premium.upgradePriceVnd(300_000);
        assertEquals(173_000, nextCash);

        assertEquals(300_000, nextCash + premiumCarry);
        assertEquals(414_000, 100_000 + premiumCash + nextCash);
        assertEquals(114_000 + 300_000, 100_000 + premiumCash + nextCash);
    }

    @Test
    void fullyUnusedQuotaRetainsFullPaidValueRegardlessOfPeriodTime() {
        PeriodValueSnapshot pro = new PeriodValueSnapshot(100_001, 100_001, 0,
                500, 5_000, 10, 50, 30, 20,
                0, 0, 0, 0, 0, 0);
        assertEquals(100_001, pro.unusedPaidValueVnd());
        assertEquals(99_999, pro.upgradePriceVnd(200_000));
    }

    @Test
    void rejectsDowngradeAndValueAlreadyReservedBeyondQuota() {
        PeriodValueSnapshot pro = new PeriodValueSnapshot(100_000, 100_000, 0,
                500, 5_000, 10, 50, 30, 20,
                0, 0, 0, 0, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> pro.upgradePriceVnd(100_000));
        assertThrows(IllegalArgumentException.class, () -> new PeriodValueSnapshot(100_000, 100_000, 0,
                10, 10, 10, 50, 30, 20,
                9, 0, 0, 2, 0, 0));
    }
}
