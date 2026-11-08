package com.techmap.payment.infrastructure.subscription;

import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;

@Validated
@ConfigurationProperties(prefix = "payment.plans")
@Data
public class PlanCatalogProperties {
    @Valid
    private PlanConfig free = new PlanConfig();
    @Valid
    private PlanConfig pro = new PlanConfig();
    @Valid
    private PlanConfig premium = new PlanConfig();
    @Valid
    private List<CreditPackageConfig> creditPackages = new ArrayList<>();

    @Data
    public static class PlanConfig {
        @NotBlank
        private String code;
        @NotBlank
        private String displayName;
        private PlanType planType;
        @Min(0)
        private long amountVnd;
        @NotNull
        private PeriodUnit periodUnit;
        @Min(1)
        private int periodCount = 1;
        @Min(0)
        private long creditsPerPeriod;
        @Min(0)
        private int storageGb;
        @Min(-1)
        private int maxRoadmaps;
        private boolean active;
        private boolean visible;

        @AssertTrue(message = "Active FREE plans must be free; active paid plans require a positive VND price and credit grant")
        public boolean isSellableConfigurationValid() {
            if (!active) return true;
            if (planType == PlanType.FREE) return amountVnd == 0;
            return (planType == PlanType.PRO || planType == PlanType.PREMIUM)
                    && amountVnd > 0 && creditsPerPeriod > 0;
        }
    }

    @Data
    public static class CreditPackageConfig {
        @NotBlank
        private String code;
        @NotBlank
        private String displayName;
        @Min(1)
        private long amountVnd;
        @Min(1)
        private long creditAmount;
        private boolean active;
        private boolean visible;

        @AssertTrue(message = "Active credit packages require a positive VND amount and credit amount")
        public boolean isSellableConfigurationValid() {
            return !active || (amountVnd > 0 && creditAmount > 0);
        }
    }
}
