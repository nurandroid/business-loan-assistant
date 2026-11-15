package com.nurlan.loanassistant.ai;

import java.util.List;

public record AnalysisReport(Verdict verdict, String summary, String rationale,
        List<Finding> positiveFactors, List<Finding> riskFactors, List<Finding> contradictions,
        List<Finding> missingInformation, List<StopFactor> stopFactors, List<String> limitations) {
    public enum Verdict { RECOMMEND_FOR_REVIEW, NOT_RECOMMENDED, INSUFFICIENT_INFORMATION }
    public enum StopKind { PERSONAL_CONSUMER_PURPOSE, EXTREME_DISPROPORTIONALITY }
    public record Finding(String text, List<String> inputRefs) {}
    public record StopFactor(StopKind kind, String text, List<String> inputRefs) {}
}
