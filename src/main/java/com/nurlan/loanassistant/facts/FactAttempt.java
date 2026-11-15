package com.nurlan.loanassistant.facts;

import com.nurlan.loanassistant.ai.BusinessFacts;
import java.time.Instant;
import java.util.UUID;
import java.util.List;

public record FactAttempt(UUID attemptId, UUID applicationId, int dataVersion, Instant createdAt,
        String state, int completedRounds, int processedRounds, List<DialogueEntry> dialogue,
        BusinessFacts facts, List<OperationView> operations,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) UUID confirmationId) {
    public record Question(UUID questionId, int round, String text) {}
    public record DialogueEntry(Question question, UUID operationId, Answer answer) {}
    public record Answer(String text, Instant acceptedAt) {}
    public record OperationView(UUID operationId, UUID applicationId, UUID attemptId, int dataVersion,
            String purpose, int expectedRound, String mode, String status, Instant createdAt,
            Instant completedAt, com.nurlan.loanassistant.ai.FactModelResult result,
            com.nurlan.loanassistant.ai.AiExtractionOperation.Error error,
            com.nurlan.loanassistant.ai.AiExtractionOperation.Metadata metadata,
            com.nurlan.loanassistant.ai.AiExtractionOperation.Cost cost) {}
}
