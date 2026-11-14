package com.nurlan.loanassistant.ai;

import java.util.UUID;

/** Trusted caller supplies one immutable saved description; no answers or edits in this stage. */
public record BusinessFactsInput(UUID attemptId, int dataVersion, String businessDescription) {
    public BusinessFactsInput {
        if (attemptId == null || dataVersion < 1) throw new IllegalArgumentException("Invalid source reference");
        MonthlyRevenueExtractor.validateSource(businessDescription);
        BusinessFactsResponseValidator.safeText(businessDescription, 10000);
    }
}
