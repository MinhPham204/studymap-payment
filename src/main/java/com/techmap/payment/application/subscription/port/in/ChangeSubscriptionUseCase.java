package com.techmap.payment.application.subscription.port.in;

import com.techmap.payment.domain.subscription.PlanType;

public interface ChangeSubscriptionUseCase {
    /**
     * Nang cap goi cho subscription the len goi gia cao hon. Quyen loi chi doi sau khi nha cung cap xac nhan
     * thanh toan (webhook); client theo doi order theo {@code orderId}.
     */
    ChangeSubscriptionResponse changeSubscription(String userId, PlanType newPlanType, String requestKey);

    /** status: PENDING_CONFIRMATION (da gui thanh toan, cho webhook) hoac FULFILLED (yeu cau lap lai sau khi xong). */
    record ChangeSubscriptionResponse(String orderId, String status) {}
}
