package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.nurlan.loanassistant.application.CreateApplicationRequest;
import com.nurlan.loanassistant.credit.*;
import java.util.UUID;

public record AnalysisInput(CreateApplicationRequest application, Confirmation confirmation,
        LoanTerms loanTerms, RepaymentPlan repaymentPlan) {
    public record Confirmation(UUID confirmationId, UUID attemptId, int dataVersion,
            int processedRounds, String confirmedAt, JsonNode facts) {}
}
