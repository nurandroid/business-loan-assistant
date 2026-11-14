package com.nurlan.loanassistant.ai;

import okhttp3.EventListener;
import java.time.Duration;
import java.util.Objects;

/** Explicit construction only. Not registered with Spring or the public REAL operation. */
public final class OpenAiBusinessFactsExtractor implements BusinessFactsExtractor {
    public static final String MODEL = OpenAiMonthlyRevenueExtractor.MODEL;
    public static final String INSTRUCTION_VERSION = "v1";
    public static final String SCHEMA_VERSION = "v1";
    public static final int MAX_OUTPUT_TOKENS = 8192;
    private final OpenAiExtractionCall call;

    public OpenAiBusinessFactsExtractor(String apiKey) {
        this(apiKey, "https://api.openai.com/v1", Duration.ofSeconds(12), Duration.ofSeconds(25), EventListener.NONE);
    }

    private OpenAiBusinessFactsExtractor(String key, String url, Duration attempt, Duration operation, EventListener events) {
        call = new OpenAiExtractionCall(key, url, attempt, operation, events,
                "business-facts-instruction-v1.txt", "business-facts-schema-v1.json", "business_facts_v1", MAX_OUTPUT_TOKENS);
    }

    static OpenAiBusinessFactsExtractor forLocalTests(String url, Duration attempt, Duration operation, EventListener events) {
        OpenAiExtractionCall.validateTestEndpoint(url, attempt, operation);
        return new OpenAiBusinessFactsExtractor(OpenAiExtractionCall.TEST_KEY, url, attempt, operation, events);
    }

    @Override public BusinessFactsResult extract(BusinessFactsInput input) {
        Objects.requireNonNull(input, "Input is required");
        return call.execute(input.businessDescription(),
                (text, metadata) -> BusinessFactsResponseValidator.validate(text, input, metadata));
    }
}
