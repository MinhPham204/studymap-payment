package com.techmap.payment;

import com.techmap.payment.application.subscription.service.GetPlansService;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.subscription.PlanCatalogAdapter;
import com.techmap.payment.infrastructure.subscription.PlanCatalogProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class GetPlansServiceTest {

    @Container
    static MongoDBContainer mongoDBContainer = new MongoDBContainer(
            DockerImageName.parse("mongo:7.0")).withCommand("--replSet", "rs0");

    @Autowired
    private GetPlansService getPlansService;

    @Test
    void returnsThreePlansFromConfiguration() {
        List<Plan> plans = getPlansService.getPlans();
        assertThat(plans).hasSize(3);
        assertThat(plans).extracting(Plan::getPlanType)
                .containsExactlyInAnyOrder(PlanType.FREE, PlanType.PRO, PlanType.ENTERPRISE);
    }

    @Test
    void freePlanHasZeroPrice() {
        List<Plan> plans = getPlansService.getPlans();
        Plan freePlan = plans.stream().filter(p -> p.getPlanType() == PlanType.FREE).findFirst().orElseThrow();
        assertThat(freePlan.getPriceUsd()).isEqualTo(0.0);
        assertThat(freePlan.getMonthlyCredits()).isEqualTo(50L);
    }
}
