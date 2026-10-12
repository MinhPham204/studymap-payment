package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.subscription.port.in.CreateSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionPersistencePort;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CreateSubscriptionService implements CreateSubscriptionUseCase {

    private final SubscriptionPersistencePort subscriptionPort;
    private final PlanCatalogPort planCatalogPort;
    private final PaymentGatewayPort paymentGatewayPort;

    @Override
    public CreateSubscriptionResponse createSubscription(String userId, PlanType planType) {
        Plan plan = planCatalogPort.findByType(planType)
                .orElseThrow(() -> new AppException(ErrorCode.INVALID_PLAN));

        subscriptionPort.findActiveByUserId(userId).ifPresent(existing -> {
            if (existing.getPlanType() == planType) {
                throw new AppException(ErrorCode.ALREADY_SUBSCRIBED);
            }
        });

        throw new AppException(ErrorCode.FEATURE_PENDING);
    }
}
