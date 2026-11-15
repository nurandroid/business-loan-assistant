package com.nurlan.loanassistant.manager;

import com.fasterxml.jackson.databind.JsonNode;
import com.nurlan.loanassistant.application.ApplicationDraft;
import com.nurlan.loanassistant.credit.AnalysisOperation;
import com.nurlan.loanassistant.facts.FactAttempt;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Manager state belongs to an analysis, independently of application/AI state. */
public final class ManagerReview {
    private ManagerReview() {}

    public record Action(UUID actionId, UUID applicationId, UUID analysisOperationId,
            int dataVersion, UUID confirmationId, String productVersion, String action,
            String fromStatus, String toStatus, String comment, String actor, Instant createdAt) {}

    public record Summary(UUID applicationId, int dataVersion, int currentDataVersion,
            boolean isCurrentDataVersion, UUID analysisOperationId, UUID confirmationId,
            String productVersion, Instant analysisCompletedAt, String businessName,
            BigDecimal requestedAmount, int termMonths, String currency, String verdict,
            String reviewStatus, Instant lastActionAt, Eligibility eligibility) {}

    public record Materials(ApplicationDraft applicationVersion, FactAttempt attempt,
            JsonNode confirmation, AnalysisOperation analysis, String reviewStatus,
            List<Action> actions, int currentDataVersion, boolean isCurrentDataVersion, Eligibility eligibility) {}

    public record LinkedReview(UUID analysisOperationId,UUID confirmationId,String productVersion,String reviewStatus) {}
    public record Eligibility(boolean confirmationSuperseded,UUID immediateSuccessorId,UUID currentSuccessorId,
            boolean takeAvailable,boolean closeAvailable,List<String> takeUnavailableReasons,List<String> closeUnavailableReasons,
            List<LinkedReview> linkedSuccessfulReviews) {}

    public record Command(int expectedDataVersion, String expectedReviewStatus, String comment) {}
    public record Saved(int status, String location, String body) {}
}
