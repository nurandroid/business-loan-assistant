package com.nurlan.loanassistant.ai;

/** Extracts evidence from fictional text; does not make a credit decision. */
public interface MonthlyRevenueExtractor {
    ExtractionResult extract(String source);

    static void validateSource(String source) {
        if (source == null || source.isBlank() || source.length() > 10000) {
            throw new IllegalArgumentException("Source must be nonblank and at most 10000 UTF-16 units");
        }
    }
}
