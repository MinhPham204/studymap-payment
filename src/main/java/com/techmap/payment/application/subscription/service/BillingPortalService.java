package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.subscription.port.in.BillingPortalUseCase;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class BillingPortalService implements BillingPortalUseCase {
    private final CardSubscriptionResolver resolver;
    private final SubscriptionBillingPort billing;

    @Override
    public String createPortalUrl(String userId) {
        // Customer lay tu subscription cua chinh user, khong nhan tu client.
        String customerId = resolver.requireCardCustomer(userId).getProviderCustomerId();
        return billing.createPortalSession(customerId);
    }
}
