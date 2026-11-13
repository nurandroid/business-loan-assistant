package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;

/** Structural/content checks cannot establish the semantic correctness of model extraction. */
final class RevenueResponseValidator {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    static ExtractionResult validate(String json, String source, ExtractionMetadata metadata) {
        try {
            if (json == null || json.length() > 65536) throw new IllegalArgumentException();
            JsonNode root = JSON.readTree(json);
            if (root == null || !root.isObject() || root.size() != 2
                    || !root.has("monthlyRevenueRub") || !root.has("evidence")) {
                throw new IllegalArgumentException();
            }
            JsonNode amount = root.get("monthlyRevenueRub");
            JsonNode evidence = root.get("evidence");
            if (amount.isNull() && evidence.isNull()) return new ExtractionResult(null, null, metadata);
            if (!amount.isNumber() || !evidence.isTextual()) throw new IllegalArgumentException();
            BigDecimal value = amount.decimalValue();
            String quote = evidence.textValue();
            if (value.signum() < 0 || value.stripTrailingZeros().scale() > 2
                    || quote.isBlank() || !source.contains(quote)) throw new IllegalArgumentException();
            return new ExtractionResult(value, quote, metadata);
        } catch (Exception ignored) {
            throw new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE, metadata);
        }
    }
}
