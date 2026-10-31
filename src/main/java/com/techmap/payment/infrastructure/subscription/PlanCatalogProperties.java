package com.techmap.payment.infrastructure.subscription;

import com.techmap.payment.domain.subscription.PlanType;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

@ConfigurationProperties(prefix = "payment.plans")
@Data
public class PlanCatalogProperties {

    private PlanConfig free = new PlanConfig();
    private PlanConfig pro = new PlanConfig();
    private PlanConfig enterprise = new PlanConfig();

    @Data
    public static class PlanConfig {
        private Integer maxRoadmaps;
        private PlanType planType;
        private long monthlyCredits;
        private int storageGb;
        private int aiGenerationsPerMonth;
        private double priceUsd;
        private String stripePriceId;
    }
}
