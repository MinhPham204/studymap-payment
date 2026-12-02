package com.techmap.payment;

import com.techmap.payment.infrastructure.PaymentUniqueIndexInitializer;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexDefinition;
import org.springframework.data.mongodb.core.index.IndexOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentUniqueIndexInitializerTest {

    @Test
    void createsUniqueIndexesForPeriodsCreditAccountsAndSubscriptions() {
        MongoTemplate template = mock(MongoTemplate.class);
        IndexOperations periods = mock(IndexOperations.class);
        IndexOperations accounts = mock(IndexOperations.class);
        IndexOperations subscriptions = mock(IndexOperations.class);
        when(template.indexOps(EntitlementPeriodDocument.class)).thenReturn(periods);
        when(template.indexOps(CreditAccountDocument.class)).thenReturn(accounts);
        when(template.indexOps(SubscriptionDocument.class)).thenReturn(subscriptions);
        IndexOperations transactions = mock(IndexOperations.class);
        when(template.indexOps(CreditTransactionDocument.class)).thenReturn(transactions);

        new PaymentUniqueIndexInitializer(template).run(null);

        ArgumentCaptor<IndexDefinition> ledger = ArgumentCaptor.forClass(IndexDefinition.class);
        verify(transactions, org.mockito.Mockito.times(2)).ensureIndex(ledger.capture());
        var reference = ledger.getAllValues().get(0);
        assertThat(reference.getIndexKeys().keySet()).isEqualTo(java.util.Set.of("reference_id"));
        assertThat(reference.getIndexOptions().getBoolean("unique")).isTrue();
        assertThat(reference.getIndexOptions().get("partialFilterExpression").toString()).contains("USAGE", "REFUND");
        var refundOf = ledger.getAllValues().get(1);
        assertThat(refundOf.getIndexKeys().keySet()).isEqualTo(java.util.Set.of("refund_of_transaction_id"));
        assertThat(refundOf.getIndexOptions().getBoolean("unique")).isTrue();
        assertThat(refundOf.getIndexOptions().getBoolean("sparse")).isTrue();

        ArgumentCaptor<IndexDefinition> period = ArgumentCaptor.forClass(IndexDefinition.class);
        ArgumentCaptor<IndexDefinition> account = ArgumentCaptor.forClass(IndexDefinition.class);
        ArgumentCaptor<IndexDefinition> subscription = ArgumentCaptor.forClass(IndexDefinition.class);
        verify(periods).ensureIndex(period.capture());
        verify(accounts).ensureIndex(account.capture());
        verify(subscriptions).ensureIndex(subscription.capture());
        assertThat(period.getValue().getIndexKeys().keySet()).isEqualTo(java.util.Set.of("period_id"));
        assertThat(period.getValue().getIndexOptions().getBoolean("unique")).isTrue();
        assertThat(account.getValue().getIndexKeys().keySet()).isEqualTo(java.util.Set.of("user_id"));
        assertThat(account.getValue().getIndexOptions().getBoolean("unique")).isTrue();
        assertThat(account.getValue().getIndexOptions().get("partialFilterExpression")).isNotNull();
        assertThat(subscription.getValue().getIndexKeys().keySet()).isEqualTo(java.util.Set.of("user_id"));
        assertThat(subscription.getValue().getIndexOptions().getBoolean("unique")).isTrue();
        assertThat(subscription.getValue().getIndexOptions().get("partialFilterExpression")).isNotNull();
    }

    @Test
    void oneFailingIndexDoesNotBlockStartupOrTheOtherIndexes() {
        MongoTemplate template = mock(MongoTemplate.class);
        IndexOperations failing = mock(IndexOperations.class);
        IndexOperations ok = mock(IndexOperations.class);
        when(template.indexOps(EntitlementPeriodDocument.class)).thenReturn(failing);
        when(template.indexOps(CreditAccountDocument.class)).thenReturn(ok);
        when(template.indexOps(SubscriptionDocument.class)).thenReturn(ok);
        when(template.indexOps(CreditTransactionDocument.class)).thenReturn(ok);
        doThrow(new org.springframework.dao.DataIntegrityViolationException("E11000 duplicate key"))
                .when(failing).ensureIndex(any());

        assertThatCode(() -> new PaymentUniqueIndexInitializer(template).run(null)).doesNotThrowAnyException();
        verify(ok, org.mockito.Mockito.times(4)).ensureIndex(any());
    }
}
