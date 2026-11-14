package com.nurlan.loanassistant.facts;

import com.nurlan.loanassistant.ai.BusinessFacts;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record FactAttempt(UUID attemptId, UUID applicationId, int dataVersion, Instant createdAt,
        String state, int completedRounds, int processedRounds, List<Object> dialogue,
        BusinessFacts facts, List<Object> operations) {}
