package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Ket thuc mot lan nang cap bang the khong thanh cong. Dung chung cho yeu cau nang cap, webhook va doi soat nen
 * moi buoc deu idempotent: goi lai (hoac hai luong cung chay) khong hoan credit hay giai phong giu cho hai lan.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripeUpgradeSettlementService {
    private final SubscriptionBillingPort billing;
    private final PaymentOrderPersistencePort orderPersistence;
    private final CreatePaymentOrderService createOrderService;
    private final SubscriptionRepository subscriptions;

    /**
     * @param invoiceId hoa don nang cap chua tra can void de huy pending update; null neu khong co hoac Stripe
     *                  da tu void (pending update het han)
     * @return true neu order duoc chuyen sang that bai o lan goi nay; false neu da ket thuc truoc do
     */
    public boolean failUpgrade(PaymentOrder order, String reason, String invoiceId) {
        PaymentOrder current = orderPersistence.findByIdAndUserId(order.id(), order.userId()).orElse(null);
        if (current == null || current.status() != PaymentOrderStatus.PENDING) return false;

        // Neu void that bai vi hoa don da duoc tra thi de ngoai le noi len: order giu PENDING cho invoice.paid.
        if (invoiceId != null) billing.voidInvoice(invoiceId);
        String customerId = subscriptions.findByUserIdAndActiveTrue(order.userId())
                .map(SubscriptionDocument::getProviderCustomerId).orElse(null);
        if (customerId != null) billing.revertUpgradeCredit(customerId, order.id());

        PaymentOrder failed;
        try {
            failed = orderPersistence.save(new PaymentOrder(current.id(), current.orderCode(),
                    current.userId(), current.orderType(), current.productSnapshot(), PaymentOrderStatus.EXPIRED,
                    current.provider(), current.paymentLinkId(), current.checkoutUrl(), current.linkExpiresAt(),
                    current.paidAt(), current.fulfilledAt(), reason, current.requestKey(), current.requestFingerprint(),
                    current.createdAt(), Instant.now(), current.version()));
        } catch (OptimisticLockingFailureException concurrentClose) {
            // Yeu cau nang cap va webhook dong cung mot order cung luc: luong thang da luu va se giai phong giu cho.
            boolean closedByOther = orderPersistence.findByIdAndUserId(order.id(), order.userId())
                    .map(latest -> latest.status() != PaymentOrderStatus.PENDING).orElse(false);
            if (closedByOther) return false;
            throw concurrentClose;
        }
        createOrderService.releaseUpgradeReservation(failed);
        log.info("Stripe upgrade order {} closed: {}", failed.id(), reason);
        return true;
    }
}
