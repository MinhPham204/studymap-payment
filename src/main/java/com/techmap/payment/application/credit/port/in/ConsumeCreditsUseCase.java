package com.techmap.payment.application.credit.port.in;

import com.techmap.payment.domain.credit.FeatureType;

public interface ConsumeCreditsUseCase {
    ConsumeResponse consume(ConsumeCommand command);

    record ConsumeCommand(String userId, FeatureType featureType, long amount, String referenceId, String description) {}
    record ConsumeResponse(long newBalance, String transactionId) {}
}
