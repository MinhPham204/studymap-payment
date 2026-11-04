package com.techmap.payment;

import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.infrastructure.payment.persistence.OrderCodeCounterDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;
import com.techmap.payment.infrastructure.payment.persistence.ProcessedPaymentCallbackDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionAllocationDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderDocument;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import org.springframework.data.mongodb.core.index.MongoPersistentEntityIndexResolver;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentPersistenceMappingTest {
    @Test
    void mapsPaymentDocumentsToStableMongoFieldsAndDeclaresUniqueIdempotencyIndexes() throws Exception {
        MongoMappingContext context = new MongoMappingContext();
        context.setSimpleTypeHolder(MongoCustomConversions.create(
                adapter -> adapter.useNativeDriverJavaTimeCodecs()).getSimpleTypeHolder());
        context.setInitialEntitySet(Set.of(PaymentOrderDocument.class, PaymentRecordDocument.class,
                ProcessedPaymentCallbackDocument.class, PaymentOrderSnapshot.class, OrderCodeCounterDocument.class,
                CreditGrantDocument.class, CreditTransactionAllocationDocument.class,
                PaymentOutboxDocument.class, RenewalReminderDocument.class));
        context.afterPropertiesSet();
        MappingMongoConverter converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
        converter.afterPropertiesSet();

        PaymentOrderDocument order = PaymentOrderDocument.builder()
                .orderCode(10001L).userId("user-1").orderType(PaymentOrderType.PRO_PERIOD)
                .status(PaymentOrderStatus.PENDING).provider("PAYOS")
                .productSnapshot(new PaymentOrderSnapshot("PRO_MONTHLY", "Pro", 99000,
                        "VND", PlanType.PRO, 500, PeriodUnit.MONTH, 1, 20))
                .build();
        Document orderDocument = new Document();
        converter.write(order, orderDocument);

        assertThat(orderDocument.getLong("order_code")).isEqualTo(10001L);
        assertThat(orderDocument.getString("user_id")).isEqualTo("user-1");
        assertThat(orderDocument.get("product_snapshot")).isInstanceOf(Map.class);
        assertThat(((Map<?, ?>) orderDocument.get("product_snapshot")).get("amountVnd")).isEqualTo(99000L);

        List<MongoPersistentEntityIndexResolver.IndexDefinitionHolder> indexes = new ArrayList<>();
        MongoPersistentEntityIndexResolver resolver = new MongoPersistentEntityIndexResolver(context);
        for (Class<?> type : List.of(PaymentOrderDocument.class, PaymentRecordDocument.class,
                ProcessedPaymentCallbackDocument.class, CreditGrantDocument.class,
                CreditTransactionAllocationDocument.class, PaymentOutboxDocument.class,
                RenewalReminderDocument.class)) {
            indexes.addAll(resolver.resolveIndexForEntity(context.getRequiredPersistentEntity(type)));
        }
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexKeys().getInteger("order_code")).isEqualTo(1);
            assertThat(index.getIndexOptions().getBoolean("unique")).isTrue();
        });
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexKeys().getInteger("user_id")).isEqualTo(1);
            assertThat(index.getIndexKeys().getInteger("request_key")).isEqualTo(1);
            assertThat(index.getIndexOptions().getBoolean("unique")).isTrue();
        });
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexKeys().getInteger("order_id")).isEqualTo(1);
            assertThat(index.getIndexOptions().getBoolean("unique")).isTrue();
        });
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexKeys().getInteger("provider_transaction_id")).isEqualTo(1);
            assertThat(index.getIndexOptions().getBoolean("unique")).isTrue();
        });
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexKeys().getInteger("callback_identity")).isEqualTo(1);
            assertThat(index.getIndexOptions().getBoolean("unique")).isTrue();
        });
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexKeys().getInteger("grant_key")).isEqualTo(1);
            assertThat(index.getIndexOptions().getBoolean("unique")).isTrue();
        });
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexKeys().getInteger("event_id")).isEqualTo(1);
            assertThat(index.getIndexOptions().getBoolean("unique")).isTrue();
        });
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexKeys().getInteger("user_id")).isEqualTo(1);
            assertThat(index.getIndexKeys().getInteger("expired_period_end")).isEqualTo(1);
            assertThat(index.getIndexOptions().getBoolean("unique")).isTrue();
        });
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexKeys().getInteger("transaction_id")).isEqualTo(1);
            assertThat(index.getIndexKeys().getInteger("grant_id")).isEqualTo(1);
            assertThat(index.getIndexOptions().getBoolean("unique")).isTrue();
        });
    }
}
