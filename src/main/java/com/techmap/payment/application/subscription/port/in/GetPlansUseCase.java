package com.techmap.payment.application.subscription.port.in;

import com.techmap.payment.domain.subscription.Plan;

import java.util.List;

public interface GetPlansUseCase {
    List<Plan> getPlans();
}
