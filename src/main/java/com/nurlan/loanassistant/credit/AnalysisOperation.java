package com.nurlan.loanassistant.credit;
import com.nurlan.loanassistant.ai.*;
import java.time.Instant;
import java.util.UUID;
public record AnalysisOperation(UUID operationId,UUID applicationId,UUID confirmationId,int dataVersion,
        String purpose,String mode,String status,Instant createdAt,Instant completedAt,Long durationMillis,
        LoanTerms loanTerms,RepaymentPlan repaymentPlan,AnalysisReport report,AiExtractionOperation.Error error,
        AiExtractionOperation.Metadata metadata,AiExtractionOperation.Cost cost) {}
