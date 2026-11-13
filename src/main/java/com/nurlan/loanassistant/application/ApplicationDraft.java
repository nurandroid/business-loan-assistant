package com.nurlan.loanassistant.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ApplicationDraft(UUID id, int dataVersion, String lifecycleStatus, String aiStatus,
        String aiVerdict, String currency, String businessName, String industry,
        int businessAgeMonths, BigDecimal requestedAmount, int termMonths, String loanPurpose,
        String businessDescription, Instant createdAt) {
    public CreateApplicationRequest request() {
        return new CreateApplicationRequest(businessName, industry, businessAgeMonths,
                requestedAmount.setScale(2), termMonths, loanPurpose, businessDescription);
    }
}
