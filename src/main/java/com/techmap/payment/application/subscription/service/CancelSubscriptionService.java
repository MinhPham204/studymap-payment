package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.in.CancelSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.SubscriptionPersistencePort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CancelSubscriptionService implements CancelSubscriptionUseCase {

    private final SubscriptionPersistencePort subscriptionPort;

    @Override
    public void cancelSubscription(String userId) {
        subscriptionPort.findActiveByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.NO_ACTIVE_SUBSCRIPTION));
        throw new AppException(ErrorCode.FEATURE_PENDING);
    }
}
