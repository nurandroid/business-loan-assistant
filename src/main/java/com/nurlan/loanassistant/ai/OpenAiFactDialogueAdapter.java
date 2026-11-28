package com.nurlan.loanassistant.ai;

import okhttp3.EventListener;
import java.time.Duration;
import java.util.Objects;

/** Explicit construction only. Not registered with Spring or the public REAL operation. */
public final class OpenAiFactDialogueAdapter implements FactDialogueAdapter {
    public static final String MODEL = OpenAiMonthlyRevenueExtractor.MODEL;
    /** Versions of the pre-V12 contract (question and readiness proposed by the provider). */
    public static final String INSTRUCTION_VERSION = FactDialogueContract.QUESTION_AND_READINESS.instructionVersion();
    public static final String SCHEMA_VERSION = FactDialogueContract.QUESTION_AND_READINESS.schemaVersion();
    public static final int MAX_OUTPUT_TOKENS = 32768;
    private final OpenAiExtractionCall legacy;
    private final OpenAiExtractionCall factsOnly;

    public OpenAiFactDialogueAdapter(String apiKey) {
        this(apiKey, "https://api.openai.com/v1", Duration.ofSeconds(12), Duration.ofSeconds(25), EventListener.NONE);
    }

    private OpenAiFactDialogueAdapter(String key, String url, Duration attempt, Duration operation, EventListener events) {
        legacy = call(FactDialogueContract.QUESTION_AND_READINESS, key, url, attempt, operation, events);
        factsOnly = call(FactDialogueContract.FACTS_ONLY, key, url, attempt, operation, events);
    }

    private static OpenAiExtractionCall call(FactDialogueContract contract, String key, String url, Duration attempt,
                                             Duration operation, EventListener events) {
        return new OpenAiExtractionCall(key, url, attempt, operation, events, contract.instructionResource(),
                contract.instructionVersion(), contract.schemaVersion(), contract.schemaResource(), contract.formatName(), MAX_OUTPUT_TOKENS);
    }

    static OpenAiFactDialogueAdapter forLocalTests(String url, Duration attempt, Duration operation, EventListener events) {
        OpenAiExtractionCall.validateTestEndpoint(url, attempt, operation);
        return new OpenAiFactDialogueAdapter(OpenAiExtractionCall.TEST_KEY, url, attempt, operation, events);
    }

    private static String serialize(FactDialogueInput input) {
        try { return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(input); }
        catch(com.fasterxml.jackson.core.JsonProcessingException ignored) { throw new IllegalArgumentException("Invalid input"); }
    }
    @Override public FactDialogueResult process(FactDialogueInput input) {
        Objects.requireNonNull(input, "Input is required");
        var selected = input.contract() == FactDialogueContract.FACTS_ONLY ? factsOnly : legacy;
        return selected.execute(serialize(input),
                (text, metadata) -> FactDialogueResponseValidator.validate(text, input, metadata));
    }
}
