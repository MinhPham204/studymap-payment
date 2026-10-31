package com.techmap.payment.domain.subscription;

public class Plan {
    private final Integer maxRoadmaps;
    private final PlanType planType;
    private final long monthlyCredits;
    private final int storageGb;
    private final int aiGenerationsPerMonth;
    private final double priceUsd;
    private final String stripePriceId;

    public Plan(PlanType planType, long monthlyCredits, int storageGb,
                int aiGenerationsPerMonth, double priceUsd, String stripePriceId) {
        this(planType, monthlyCredits, storageGb, aiGenerationsPerMonth, priceUsd, stripePriceId, null);
    }

    public Plan(PlanType planType, long monthlyCredits, int storageGb,
                int aiGenerationsPerMonth, double priceUsd, String stripePriceId, Integer maxRoadmaps) {
        this.maxRoadmaps = maxRoadmaps;
        this.planType = planType;
        this.monthlyCredits = monthlyCredits;
        this.storageGb = storageGb;
        this.aiGenerationsPerMonth = aiGenerationsPerMonth;
        this.priceUsd = priceUsd;
        this.stripePriceId = stripePriceId;
    }

    public Integer getMaxRoadmaps() { return maxRoadmaps; }
    public PlanType getPlanType() { return planType; }
    public long getMonthlyCredits() { return monthlyCredits; }
    public int getStorageGb() { return storageGb; }
    public int getAiGenerationsPerMonth() { return aiGenerationsPerMonth; }
    public double getPriceUsd() { return priceUsd; }
    public String getStripePriceId() { return stripePriceId; }
}
