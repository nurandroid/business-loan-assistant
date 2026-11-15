package com.nurlan.loanassistant.ai;

public interface AnalysisAdapter {
    /** Read-only capability check. Must never invoke a provider or change state.
     * Unrestricted adapters (REAL and explicit test providers) accept all valid inputs. */
    default boolean supports(AnalysisInput input) {return true;}
    AnalysisResult analyze(AnalysisInput input);
}
