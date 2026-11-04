package com.techmap.payment.application.payment.service;

import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderRepository;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GetPaymentHistoryServiceTest {
    @Mock PaymentRecordRepository paymentRepository;
    @Mock PaymentOrderRepository orderRepository;

    @Test
    void returnsOwnerScopedVndDtoAndCapsPageSizeWithoutProviderInternals() {
        Instant paidAt = Instant.parse("2026-11-04T11:00:00Z");
        PaymentRecordDocument payment = PaymentRecordDocument.builder().id("payment-1").orderId("order-1")
                .providerTransactionId("secret-provider-ref").orderCode(7001L).userId("user-1")
                .provider("PAYOS").amountVnd(99000).currency("VND").status("PAID")
                .paymentLinkId("provider-link-id").paidAt(paidAt).build();
        PaymentRecordDocument topUp = PaymentRecordDocument.builder().id("payment-2").orderId("order-2")
                .providerTransactionId("secret-provider-ref-2").orderCode(7002L).userId("user-1")
                .provider("PAYOS").amountVnd(5000).currency("VND").status("PAID")
                .paymentLinkId("provider-link-id-2").paidAt(paidAt.minusSeconds(60)).build();
        when(paymentRepository.findByUserIdOrderByPaidAtDesc(eq("user-1"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(payment, topUp)));
        when(orderRepository.findById("order-1")).thenReturn(Optional.of(PaymentOrderDocument.builder()
                .id("order-1").orderType(PaymentOrderType.PRO_PERIOD)
                .productSnapshot(new PaymentOrderSnapshot("PRO_MONTHLY", "PRO hàng tháng", 99000,
                        "VND", PlanType.PRO, 500, PeriodUnit.MONTH, 1, 20)).build()));
        when(orderRepository.findById("order-2")).thenReturn(Optional.of(PaymentOrderDocument.builder()
                .id("order-2").orderType(PaymentOrderType.CREDIT_TOP_UP)
                .productSnapshot(new PaymentOrderSnapshot("CREDIT_100", "100 Credits", 5000,
                        "VND", null, 100, null, 0, 0)).build()));
        GetPaymentHistoryService service = new GetPaymentHistoryService(paymentRepository, orderRepository);

        var page = service.getForUser("user-1", PageRequest.of(2, 500));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(paymentRepository).findByUserIdOrderByPaidAtDesc(eq("user-1"), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
        var item = page.getContent().getFirst();
        assertThat(item.orderCode()).isEqualTo(7001);
        assertThat(item.orderType()).isEqualTo(PaymentOrderType.PRO_PERIOD);
        assertThat(item.productCode()).isEqualTo("PRO_MONTHLY");
        assertThat(item.productName()).isEqualTo("PRO hàng tháng");
        assertThat(item.amountVnd()).isEqualTo(99000);
        assertThat(item.currency()).isEqualTo("VND");
        assertThat(item.paidAt()).isEqualTo(paidAt);
        assertThat(item.toString()).doesNotContain("secret-provider-ref", "provider-link-id", "user-1");
        var topUpItem = page.getContent().get(1);
        assertThat(topUpItem.orderType()).isEqualTo(PaymentOrderType.CREDIT_TOP_UP);
        assertThat(topUpItem.productCode()).isEqualTo("CREDIT_100");
        assertThat(topUpItem.amountVnd()).isEqualTo(5000);
    }
}
