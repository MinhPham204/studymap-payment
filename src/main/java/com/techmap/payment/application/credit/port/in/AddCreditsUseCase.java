package com.techmap.payment.application.credit.port.in;

import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;

public interface AddCreditsUseCase {
    AddCreditsResponse addCredits(AddCreditsCommand command);

    record AddCreditsCommand(String userId, TransactionType type, long amount,
                             FeatureType featureType, String description, String referenceId) {}
    record AddCreditsResponse(long newBalance, String transactionId) {}
}
