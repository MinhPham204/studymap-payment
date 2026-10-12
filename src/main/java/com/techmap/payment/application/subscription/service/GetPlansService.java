package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.subscription.port.in.GetPlansUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.Plan;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class GetPlansService implements GetPlansUseCase {

    private final PlanCatalogPort planCatalogPort;

    @Override
    public List<Plan> getPlans() {
        return planCatalogPort.getAllPlans();
    }
}
