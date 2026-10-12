package com.techmap.payment.application.payment.port.out;

import com.techmap.payment.domain.stripe.PaymentHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface PaymentHistoryPersistencePort {
    PaymentHistory save(PaymentHistory history);
    Page<PaymentHistory> findByUserId(String userId, Pageable pageable);
}
