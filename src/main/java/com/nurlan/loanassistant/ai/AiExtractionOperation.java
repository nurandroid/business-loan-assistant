package com.nurlan.loanassistant.ai;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AiExtractionOperation(UUID operationId, UUID applicationId, int dataVersion,
        String purpose, String mode, String status, Instant createdAt, Instant completedAt,
        Long durationMillis, Result result, Error error, Metadata metadata, Cost cost) {
    public record Result(BigDecimal monthlyRevenueRub, String evidence) {}
    public record Error(String code, String message) {}
    public record Metadata(String model, String instructionVersion, String schemaVersion,
            Integer sends, Long inputTokens, Long outputTokens) {}
    public record Cost(String accountingStatus, BigDecimal reservedUsd, BigDecimal estimatedUsd,
            String pricingVersion, BigDecimal inputUsdPerMillion, BigDecimal outputUsdPerMillion) {}
}
