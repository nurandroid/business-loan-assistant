package com.nurlan.loanassistant.ai;

/**
 * Closed, internal-only vocabulary explaining why the fact-dialogue validation path rejected a response.
 * It carries no text from the model, the user or an exception. It is never exposed through the public API
 * or persisted. Failures raised outside the instrumented validator/trusted-link path are UNCLASSIFIED.
 */
public enum DialogueValidationReason {
    JSON_SYNTAX, SHAPE,
    /** Before the round limit: sufficient=true together with a question. */
    SUFFICIENT_WITH_QUESTION,
    /** Before the round limit: sufficient=false without a question. */
    INSUFFICIENT_WITHOUT_QUESTION,
    /** A question proposed at the round limit. */
    QUESTION_AT_ROUND_LIMIT,
    /** sufficient=true while any fact is in CONFLICT. */
    SUFFICIENT_WITH_CONFLICT,
    FACT_STATE, VALUE_OR_PERIOD, PROVENANCE,
    CITATION_MEMBERSHIP, DUPLICATE_CANDIDATE, TEXT_BOUNDS, CAPACITY, TRUSTED_LINK, UNCLASSIFIED
}
