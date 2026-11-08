package com.techmap.payment.domain.subscription;

/** Immutable paid entitlement snapshot used to value unused quota during an upgrade. */
public record PeriodValueSnapshot(
        long periodValueVnd,
        long cashPaidVnd,
        long carryInVnd,
        long creditQuota,
        long uploadQuotaBytes,
        long roadmapQuota,
        int creditWeightPercent,
        int uploadWeightPercent,
        int roadmapWeightPercent,
        long creditUsed,
        long uploadUsedBytes,
        long roadmapsCreated,
        long creditReserved,
        long uploadReservedBytes,
        long roadmapsReserved) {

    public PeriodValueSnapshot {
        if (periodValueVnd < 0 || cashPaidVnd < 0 || carryInVnd < 0
                || periodValueVnd != Math.addExact(cashPaidVnd, carryInVnd)
                || creditQuota < 0 || uploadQuotaBytes < 0 || roadmapQuota < 0
                || creditUsed < 0 || uploadUsedBytes < 0 || roadmapsCreated < 0
                || creditReserved < 0 || uploadReservedBytes < 0 || roadmapsReserved < 0
                || creditUsed + creditReserved > creditQuota
                || uploadUsedBytes + uploadReservedBytes > uploadQuotaBytes
                || roadmapsCreated + roadmapsReserved > roadmapQuota
                || creditWeightPercent < 0 || uploadWeightPercent < 0 || roadmapWeightPercent < 0
                || creditWeightPercent + uploadWeightPercent + roadmapWeightPercent != 100) {
            throw new IllegalArgumentException("Invalid paid entitlement snapshot");
        }
    }

    public long unusedPaidValueVnd() {
        return Math.min(periodValueVnd, Math.addExact(Math.addExact(unusedCreditValueVnd(),
                unusedUploadValueVnd()), unusedRoadmapValueVnd()));
    }

    public long unusedCreditValueVnd() {
        return unusedValue(periodValueVnd * creditWeightPercent / 100, creditQuota, creditUsed + creditReserved);
    }

    public long unusedUploadValueVnd() {
        return unusedValue(periodValueVnd * uploadWeightPercent / 100, uploadQuotaBytes,
                uploadUsedBytes + uploadReservedBytes);
    }

    public long unusedRoadmapValueVnd() {
        long creditBucket = periodValueVnd * creditWeightPercent / 100;
        long uploadBucket = periodValueVnd * uploadWeightPercent / 100;
        long roadmapBucket = periodValueVnd - creditBucket - uploadBucket;
        return unusedValue(roadmapBucket, roadmapQuota, roadmapsCreated + roadmapsReserved);
    }

    public long upgradePriceVnd(long newPlanPriceVnd) {
        if (newPlanPriceVnd <= periodValueVnd) {
            throw new IllegalArgumentException("Upgrade target must have a higher price");
        }
        return Math.max(0L, newPlanPriceVnd - Math.min(newPlanPriceVnd, unusedPaidValueVnd()));
    }

    private long unusedValue(long bucketValue, long quota, long used) {
        if (quota == 0 || bucketValue == 0) return 0;
        long unused = Math.max(0, quota - used);
        return bucketValue * unused / quota;
    }
}
