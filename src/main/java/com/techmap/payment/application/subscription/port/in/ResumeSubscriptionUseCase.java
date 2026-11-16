package com.techmap.payment.application.subscription.port.in;

public interface ResumeSubscriptionUseCase {
    /** Go bo huy cuoi ky cua subscription the khi ky chua ket thuc. */
    void resumeSubscription(String userId);
}
