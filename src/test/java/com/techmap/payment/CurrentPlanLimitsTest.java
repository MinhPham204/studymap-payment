package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.in.GetCurrentSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.service.GetCurrentPlanLimitsService;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanLimits;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.Subscription;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CurrentPlanLimitsTest {
    private final GetCurrentSubscriptionUseCase subscriptions = mock(GetCurrentSubscriptionUseCase.class);
    private final PlanCatalogPort catalog = mock(PlanCatalogPort.class);
    private final GetCurrentPlanLimitsService service = new GetCurrentPlanLimitsService(subscriptions, catalog);

    @BeforeEach
    void setup() {
        when(subscriptions.getCurrent(anyString())).thenReturn(subscription(PlanType.FREE));
        when(catalog.findByType(PlanType.FREE)).thenReturn(Optional.of(plan(PlanType.FREE, 5, 1)));
        when(catalog.findByType(PlanType.PRO)).thenReturn(Optional.of(plan(PlanType.PRO, 50, 20)));
    }

    @Test
    void productionCatalogBindsCurrentPlanLimits() {
        var yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        var source = new MapConfigurationPropertySource(yaml.getObject());
        var bound = new Binder(source).bind("payment.plans", Bindable.of(
                com.techmap.payment.infrastructure.subscription.PlanCatalogProperties.class)).get();

        assertThat(bound.getFree().getMaxRoadmaps()).isEqualTo(5);
        assertThat(bound.getPro().getMaxRoadmaps()).isEqualTo(50);
        assertThat(bound.getFree().getCreditsPerPeriod()).isEqualTo(50);
        assertThat(bound.getPro().getStorageGb()).isEqualTo(20);
    }

    @Test
    void resolvesLimitsFromTheEffectivePlan() {
        assertThat(service.getCurrentLimits("teacher")).isEqualTo(new PlanLimits(5, 1L << 30));

        when(subscriptions.getCurrent("teacher")).thenReturn(subscription(PlanType.PRO));
        assertThat(service.getCurrentLimits("teacher")).isEqualTo(new PlanLimits(50, 20L << 30));
    }

    @Test
    void rejectsInvalidCatalogLimits() {
        when(catalog.findByType(PlanType.FREE)).thenReturn(Optional.of(plan(PlanType.FREE, -2, 1)));
        assertThatThrownBy(() -> service.getCurrentLimits("teacher"))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.PLAN_LIMITS_UNAVAILABLE));

        when(catalog.findByType(PlanType.FREE)).thenReturn(Optional.of(plan(PlanType.FREE, 5, 0)));
        assertThatThrownBy(() -> service.getCurrentLimits("teacher")).isInstanceOf(AppException.class);
    }

    private static Subscription subscription(PlanType type) {
        var now = Instant.now();
        return new Subscription("sub-1", "teacher", null, null, type, SubscriptionStatus.ACTIVE,
                now, null, false, true, now, now, null);
    }

    private static Plan plan(PlanType type, int maxRoadmaps, int storageGb) {
        return new Plan(type.name(), type.name(), type, 0, PeriodUnit.MONTH, 1,
                50, storageGb, maxRoadmaps, true, true);
    }
}
