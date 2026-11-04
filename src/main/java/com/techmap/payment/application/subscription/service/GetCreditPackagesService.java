package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.CreditPackage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class GetCreditPackagesService {
    private final PlanCatalogPort planCatalogPort;

    public List<CreditPackage> getPackages() {
        return planCatalogPort.getCreditPackages();
    }
}
