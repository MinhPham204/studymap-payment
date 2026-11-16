package com.techmap.payment.application.subscription.port.in;

public interface BillingPortalUseCase {
    /** URL trang quan ly the (chi cap nhat the va xem hoa don) cua chinh user. */
    String createPortalUrl(String userId);
}
