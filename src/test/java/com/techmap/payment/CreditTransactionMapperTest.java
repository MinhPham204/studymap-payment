package com.techmap.payment;

import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.infrastructure.credit.mapper.CreditTransactionMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CreditTransactionMapperTest {

    @Test
    void everyStoredFieldSurvivesTheRoundTrip() {
        var refund = new CreditTransaction("tx-2", "account-1", TransactionType.REFUND, 10,
                FeatureType.AI_GENERATION, "Refund of ref-1", "refund:ref-1", true, Instant.now(), Instant.now(), null,
                CreditSource.PURCHASE, Instant.now(), List.of(), "fingerprint", "usage-1");

        var document = CreditTransactionMapper.toDocument(refund);
        var restored = CreditTransactionMapper.toDomain(document);

        // Without the stored link, "this debit was already refunded" can never be answered.
        assertThat(document.getRefundOfTransactionId()).isEqualTo("usage-1");
        assertThat(restored.getRefundOfTransactionId()).isEqualTo("usage-1");
        assertThat(restored.getReferenceId()).isEqualTo("refund:ref-1");
        assertThat(restored.getType()).isEqualTo(TransactionType.REFUND);
        assertThat(restored.getAmount()).isEqualTo(10);
        assertThat(restored.getAccountId()).isEqualTo("account-1");
        assertThat(restored.getFeatureType()).isEqualTo(FeatureType.AI_GENERATION);
        assertThat(restored.getRequestFingerprint()).isEqualTo("fingerprint");
        assertThat(restored.getSource()).isEqualTo(CreditSource.PURCHASE);
    }

    @Test
    void aDebitStoresNoRefundLinkSoTheSparseIndexSkipsIt() {
        var usage = new CreditTransaction("tx-1", "account-1", TransactionType.USAGE, -10,
                FeatureType.AI_GENERATION, "d", "ref-1", true, Instant.now(), Instant.now(), null);

        assertThat(CreditTransactionMapper.toDocument(usage).getRefundOfTransactionId()).isNull();
    }
}
