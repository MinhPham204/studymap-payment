package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.in.ChangeSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.SubscriptionPersistencePort;
import com.techmap.payment.domain.subscription.PlanType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ChangeSubscriptionService implements ChangeSubscriptionUseCase {

    private final SubscriptionPersistencePort subscriptionPort;

    @Override
    public void changeSubscription(String userId, PlanType newPlanType) {
        subscriptionPort.findActiveByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.NO_ACTIVE_SUBSCRIPTION));
        throw new AppException(ErrorCode.FEATURE_PENDING);
    }
}
