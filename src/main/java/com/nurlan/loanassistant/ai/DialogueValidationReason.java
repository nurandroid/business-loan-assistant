package com.nurlan.loanassistant.ai;

/**
 * Closed, internal-only vocabulary explaining why the fact-dialogue validation path rejected a response.
 * It carries no text from the model, the user or an exception. It is never exposed through the public API
 * or persisted. Failures raised outside the instrumented validator/trusted-link path are UNCLASSIFIED.
 */
public enum DialogueValidationReason {
    JSON_SYNTAX, SHAPE, DIALOGUE_RULE, FACT_STATE, VALUE_OR_PERIOD, PROVENANCE,
    CITATION_MEMBERSHIP, DUPLICATE_CANDIDATE, TEXT_BOUNDS, CAPACITY, TRUSTED_LINK, UNCLASSIFIED
}
