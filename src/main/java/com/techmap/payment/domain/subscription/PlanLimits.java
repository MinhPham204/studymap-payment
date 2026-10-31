package com.techmap.payment.domain.subscription;

/** Bytes use 1024^3 per configured storageGb; -1 maxRoadmaps means unlimited. */
public record PlanLimits(int maxRoadmaps, long maxStoragePerRoadmap) {}
