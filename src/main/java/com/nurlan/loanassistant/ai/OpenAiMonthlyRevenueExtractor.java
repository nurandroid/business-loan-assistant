package com.nurlan.loanassistant.ai;

import okhttp3.EventListener;
import java.time.Duration;

/** Explicitly constructed; public monthly extraction behavior is unchanged. */
public final class OpenAiMonthlyRevenueExtractor implements MonthlyRevenueExtractor {
    public static final String MODEL = "gpt-5.4-mini-2026-03-17";
    public static final String INSTRUCTION_VERSION = "v1";
    public static final String SCHEMA_VERSION = "v1";
    static final String TEST_KEY = OpenAiExtractionCall.TEST_KEY;
    private final OpenAiExtractionCall call;

    public OpenAiMonthlyRevenueExtractor(String apiKey) {
        this(apiKey, "https://api.openai.com/v1", Duration.ofSeconds(12), Duration.ofSeconds(25), EventListener.NONE);
    }

    private OpenAiMonthlyRevenueExtractor(String key, String url, Duration attempt, Duration operation, EventListener events) {
        call = new OpenAiExtractionCall(key, url, attempt, operation, events,
                "monthly-revenue-instruction-v1.txt", "monthly-revenue-schema-v1.json", "monthly_revenue_v1", 512);
    }

    static OpenAiMonthlyRevenueExtractor forLocalTests(String url, Duration attempt, Duration operation, EventListener events) {
        OpenAiExtractionCall.validateTestEndpoint(url, attempt, operation);
        return new OpenAiMonthlyRevenueExtractor(TEST_KEY, url, attempt, operation, events);
    }

    @Override public ExtractionResult extract(String source) {
        MonthlyRevenueExtractor.validateSource(source);
        return call.execute(source, (text, metadata) -> RevenueResponseValidator.validate(text, source, metadata));
    }
}
