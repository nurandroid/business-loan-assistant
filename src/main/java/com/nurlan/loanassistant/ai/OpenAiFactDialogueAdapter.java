package com.nurlan.loanassistant.ai;

import okhttp3.EventListener;
import java.time.Duration;
import java.util.Objects;

/** Explicit construction only. Not registered with Spring or the public REAL operation. */
public final class OpenAiFactDialogueAdapter implements FactDialogueAdapter {
    public static final String MODEL = OpenAiMonthlyRevenueExtractor.MODEL;
    public static final String INSTRUCTION_VERSION = "v3";
    public static final String SCHEMA_VERSION = "v1";
    public static final int MAX_OUTPUT_TOKENS = 32768;
    private final OpenAiExtractionCall call;

    public OpenAiFactDialogueAdapter(String apiKey) {
        this(apiKey, "https://api.openai.com/v1", Duration.ofSeconds(12), Duration.ofSeconds(25), EventListener.NONE);
    }

    private OpenAiFactDialogueAdapter(String key, String url, Duration attempt, Duration operation, EventListener events) {
        call = new OpenAiExtractionCall(key, url, attempt, operation, events,
                "fact-dialogue-instruction-v3.txt", INSTRUCTION_VERSION, "fact-dialogue-schema-v1.json", "fact_dialogue_v1", MAX_OUTPUT_TOKENS);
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
        return call.execute(serialize(input),
                (text, metadata) -> FactDialogueResponseValidator.validate(text, input, metadata));
    }
}
