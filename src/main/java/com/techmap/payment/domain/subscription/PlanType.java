package com.techmap.payment.domain.subscription;

public enum PlanType {
    FREE, PRO, PREMIUM, ENTERPRISE;

    public boolean isPaid() {
        return this != FREE;
    }
}
