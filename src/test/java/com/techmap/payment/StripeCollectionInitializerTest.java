package com.techmap.payment;

import com.techmap.payment.infrastructure.stripe.StripeCatalogRefDocument;
import com.techmap.payment.infrastructure.stripe.StripeCollectionInitializer;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefDocument;
import com.techmap.payment.infrastructure.stripe.StripeWebhookEventDocument;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexDefinition;
import org.springframework.data.mongodb.core.index.IndexOperations;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StripeCollectionInitializerTest {

    @Test
    void createsMissingCollectionsAndUniqueIndexes() {
        MongoTemplate template = mock(MongoTemplate.class);
        IndexOperations eventOps = mock(IndexOperations.class);
        IndexOperations catalogOps = mock(IndexOperations.class);
        IndexOperations customerOps = mock(IndexOperations.class);
        when(template.collectionExists(StripeWebhookEventDocument.class)).thenReturn(false);
        when(template.collectionExists(StripeCatalogRefDocument.class)).thenReturn(false);
        when(template.collectionExists(StripeCustomerRefDocument.class)).thenReturn(false);
        when(template.indexOps(StripeWebhookEventDocument.class)).thenReturn(eventOps);
        when(template.indexOps(StripeCatalogRefDocument.class)).thenReturn(catalogOps);
        when(template.indexOps(StripeCustomerRefDocument.class)).thenReturn(customerOps);

        new StripeCollectionInitializer(template).run(null);

        verify(template).createCollection(StripeWebhookEventDocument.class);
        verify(template).createCollection(StripeCatalogRefDocument.class);
        verify(template).createCollection(StripeCustomerRefDocument.class);
        ArgumentCaptor<IndexDefinition> event = ArgumentCaptor.forClass(IndexDefinition.class);
        ArgumentCaptor<IndexDefinition> catalog = ArgumentCaptor.forClass(IndexDefinition.class);
        ArgumentCaptor<IndexDefinition> customer = ArgumentCaptor.forClass(IndexDefinition.class);
        verify(eventOps).ensureIndex(event.capture());
        verify(catalogOps).ensureIndex(catalog.capture());
        verify(customerOps).ensureIndex(customer.capture());
        assertThat(event.getValue().getIndexKeys().keySet()).isEqualTo(java.util.Set.of("event_id"));
        assertThat(event.getValue().getIndexOptions().getBoolean("unique")).isTrue();
        assertThat(catalog.getValue().getIndexKeys().keySet()).isEqualTo(java.util.Set.of("ref_key"));
        assertThat(catalog.getValue().getIndexOptions().getBoolean("unique")).isTrue();
        assertThat(customer.getValue().getIndexKeys().keySet()).isEqualTo(java.util.Set.of("user_id"));
        assertThat(customer.getValue().getIndexOptions().getBoolean("unique")).isTrue();
    }

    @Test
    void doesNotRecreateExistingCollections() {
        MongoTemplate template = mock(MongoTemplate.class);
        when(template.collectionExists(any(Class.class))).thenReturn(true);
        when(template.indexOps(any(Class.class))).thenReturn(mock(IndexOperations.class));

        new StripeCollectionInitializer(template).run(null);

        verify(template, never()).createCollection(any(Class.class));
    }
}
