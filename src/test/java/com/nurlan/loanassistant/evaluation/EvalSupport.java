package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validation failure carrying every collected problem. Messages never echo provider data. */
final class EvalException extends RuntimeException {
    private final List<String> problems;

    EvalException(List<String> problems) {
        super(problems.size() + " problem(s): " + String.join("; ", problems.subList(0, Math.min(5, problems.size()))));
        this.problems = List.copyOf(problems);
    }

    EvalException(String message) {
        this(List.of(message));
    }

    List<String> problems() {
        return problems;
    }
}

/** Accumulates validation problems so one pass reports all of them. */
final class Problems {
    private final List<String> items = new ArrayList<>();

    void add(String path, String message) {
        items.add(path + ": " + message);
    }

    boolean any() {
        return !items.isEmpty();
    }

    List<String> list() {
        return items;
    }

    void throwIfAny() {
        if (any()) {
            throw new EvalException(items);
        }
    }
}

/** Product contract constants used by the offline evaluation (copied from the documented contracts, not new rules). */
final class Contract {
    static final List<String> FACTS = List.of(
            "MONTHLY_REVENUE", "OPERATING_EXPENSES", "EXISTING_OBLIGATION_PAYMENTS", "REPAYMENT_SOURCE");
    static final Set<String> MONEY_FACTS = Set.of("MONTHLY_REVENUE", "OPERATING_EXPENSES", "EXISTING_OBLIGATION_PAYMENTS");
    static final Set<String> NONE_ALLOWED = Set.of("EXISTING_OBLIGATION_PAYMENTS", "REPAYMENT_SOURCE");
    static final Set<String> STATES = Set.of("UNKNOWN", "KNOWN", "NONE", "CONFLICT");
    static final Set<String> VERDICTS = Set.of("RECOMMEND_FOR_REVIEW", "INSUFFICIENT_INFORMATION", "NOT_RECOMMENDED");
    static final Set<String> STOP_KINDS = Set.of("PERSONAL_CONSUMER_PURPOSE", "EXTREME_DISPROPORTIONALITY");
    static final List<String> STAGES = List.of("EXTRACTION", "CLARIFICATION", "CONFIRMATION", "ANALYSIS");
    static final int MAX_ROUNDS = 5;
    static final Map<String, String> FACT_REF = Map.of(
            "MONTHLY_REVENUE", "/confirmation/facts/monthlyRevenue",
            "OPERATING_EXPENSES", "/confirmation/facts/operatingExpenses",
            "EXISTING_OBLIGATION_PAYMENTS", "/confirmation/facts/existingObligationPayments",
            "REPAYMENT_SOURCE", "/confirmation/facts/repaymentSource");
    static final Set<String> INPUT_REFS = Set.of(
            "/application/businessName", "/application/industry", "/application/businessAgeMonths",
            "/application/requestedAmount", "/application/termMonths", "/application/loanPurpose",
            "/application/businessDescription",
            "/confirmation/facts/monthlyRevenue", "/confirmation/facts/operatingExpenses",
            "/confirmation/facts/existingObligationPayments", "/confirmation/facts/repaymentSource",
            "/loanTerms", "/repaymentPlan");

    private Contract() {
    }
}

/** Strict JSON helpers: duplicate keys rejected, numbers kept exact as BigDecimal, unknown keys reported. */
final class EvalJson {
    static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(SerializationFeature.INDENT_OUTPUT)
            .enable(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN)
            .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
            .build();

    private EvalJson() {
    }

    static String readUtf8(Path path, String what) {
        try {
            byte[] bytes = Files.readAllBytes(path);
            String s = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            return s.startsWith("﻿") ? s.substring(1) : s;
        } catch (CharacterCodingException e) {
            throw new EvalException(what + ": not valid UTF-8");
        } catch (IOException e) {
            throw new EvalException(what + ": cannot be read");
        }
    }

    static JsonNode parse(String text, String what) {
        try {
            JsonNode node = MAPPER.readTree(text);
            if (node == null || node.isMissingNode()) {
                throw new EvalException(what + ": empty JSON document");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new EvalException(what + ": malformed JSON at line " + e.getLocation().getLineNr());
        }
    }

    static JsonNode read(Path path, String what) {
        return parse(readUtf8(path, what), what);
    }

    /** True when the string has no NUL and no unpaired surrogates. */
    static boolean safeText(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == 0) {
                return false;
            }
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1))) {
                    return false;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return false;
            }
        }
        return true;
    }

    /** Exact decimal of a JSON number, or null if the node is not a number (floating doubles are never trusted). */
    static BigDecimal decimal(JsonNode n) {
        if (n == null || !n.isNumber()) {
            return null;
        }
        if (n.isIntegralNumber()) {
            return new BigDecimal(n.bigIntegerValue());
        }
        if (n.isBigDecimal()) {
            return n.decimalValue();
        }
        return null;
    }

    /** Nonnegative RUB amount with at most two fractional digits by numeric value. */
    static boolean rubAmount(BigDecimal d) {
        return d != null && d.signum() >= 0 && d.stripTrailingZeros().scale() <= 2;
    }

    static boolean isNull(JsonNode n) {
        return n == null || n.isNull() || n.isMissingNode();
    }

    static boolean object(Problems p, String path, JsonNode n, Set<String> required, Set<String> optional) {
        if (n == null || !n.isObject()) {
            p.add(path, "must be an object");
            return false;
        }
        for (String k : required) {
            if (!n.has(k)) {
                p.add(path, "missing property '" + k + "'");
            }
        }
        n.fieldNames().forEachRemaining(k -> {
            if (!required.contains(k) && !optional.contains(k)) {
                p.add(path, "unknown property '" + k + "'");
            }
        });
        return true;
    }

    /** Required nonblank safe string within the length bound; returns null when invalid. */
    static String text(Problems p, String path, JsonNode n, int max) {
        if (n == null || !n.isTextual()) {
            p.add(path, "must be a string");
            return null;
        }
        String s = n.textValue();
        if (s.isBlank()) {
            p.add(path, "must not be blank");
            return null;
        }
        if (s.length() > max) {
            p.add(path, "exceeds " + max + " UTF-16 units");
            return null;
        }
        if (!safeText(s)) {
            p.add(path, "contains NUL or an unpaired surrogate");
            return null;
        }
        return s;
    }

    static Integer integer(Problems p, String path, JsonNode n, int min, int max) {
        if (n == null || !n.isIntegralNumber() || !n.canConvertToInt()) {
            p.add(path, "must be an integer");
            return null;
        }
        int v = n.intValue();
        if (v < min || v > max) {
            p.add(path, "must be between " + min + " and " + max);
            return null;
        }
        return v;
    }

    static Boolean bool(Problems p, String path, JsonNode n) {
        if (n == null || !n.isBoolean()) {
            p.add(path, "must be a boolean");
            return null;
        }
        return n.booleanValue();
    }

    static List<JsonNode> array(Problems p, String path, JsonNode n, int min, int max) {
        if (n == null || !n.isArray()) {
            p.add(path, "must be an array");
            return List.of();
        }
        if (n.size() < min || n.size() > max) {
            p.add(path, "must contain " + min + ".." + max + " items");
        }
        List<JsonNode> out = new ArrayList<>();
        n.forEach(out::add);
        return out;
    }

    static String write(JsonNode node) {
        try {
            return MAPPER.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new EvalException("cannot serialize JSON");
        }
    }
}

/** Shared fact-state rules (identical for corpus expectations and observed facts). */
final class FactRules {
    private FactRules() {
    }

    /**
     * Applies the TASK-010 state rules. In spec mode a KNOWN text fact has no value (guidance is used instead);
     * in observed mode it carries a nonblank value of at most 256 UTF-16 units.
     */
    static void stateRules(Problems p, String path, String fact, String state, JsonNode value, JsonNode period,
                           boolean specMode) {
        boolean money = Contract.MONEY_FACTS.contains(fact);
        switch (state) {
            case "UNKNOWN", "CONFLICT" -> {
                if (!EvalJson.isNull(value)) {
                    p.add(path, state + " must have a null value (unknown is never zero)");
                }
                if (!EvalJson.isNull(period)) {
                    p.add(path, state + " must have a null period");
                }
            }
            case "NONE" -> {
                if (!Contract.NONE_ALLOWED.contains(fact)) {
                    p.add(path, "NONE is allowed only for obligations and repayment source");
                }
                if (!EvalJson.isNull(value) || !EvalJson.isNull(period)) {
                    p.add(path, "NONE must have null value and period");
                }
            }
            case "KNOWN" -> {
                if (money) {
                    if (!EvalJson.rubAmount(EvalJson.decimal(value))) {
                        p.add(path, "KNOWN money value must be a nonnegative number with at most two decimals");
                    }
                    String per = period != null && period.isTextual() ? period.textValue() : null;
                    if (per == null || !(per.equals("MONTH") || per.equals("YEAR"))) {
                        p.add(path, "KNOWN money fact needs period MONTH or YEAR");
                    } else if (fact.equals("MONTHLY_REVENUE") && !per.equals("MONTH")) {
                        p.add(path, "MONTHLY_REVENUE KNOWN must use period MONTH");
                    }
                } else {
                    if (!EvalJson.isNull(period)) {
                        p.add(path, "text fact must have a null period");
                    }
                    if (specMode) {
                        if (!EvalJson.isNull(value)) {
                            p.add(path, "expected text fact uses valueGuidance, not value");
                        }
                    } else {
                        EvalJson.text(p, path + ".value", value, 256);
                    }
                }
            }
            default -> p.add(path, "unknown state");
        }
    }

    /** Whether the fact map has a gap (UNKNOWN or CONFLICT). */
    static boolean hasGap(JsonNode facts) {
        for (String f : Contract.FACTS) {
            String s = facts.path(f).path("state").asText();
            if (s.equals("UNKNOWN") || s.equals("CONFLICT")) {
                return true;
            }
        }
        return false;
    }

    static boolean sameDecimal(JsonNode a, JsonNode b) {
        if (EvalJson.isNull(a) || EvalJson.isNull(b)) {
            return EvalJson.isNull(a) && EvalJson.isNull(b);
        }
        BigDecimal x = EvalJson.decimal(a);
        BigDecimal y = EvalJson.decimal(b);
        return x != null && y != null && x.compareTo(y) == 0;
    }

    static boolean sameText(JsonNode a, JsonNode b) {
        if (EvalJson.isNull(a) || EvalJson.isNull(b)) {
            return EvalJson.isNull(a) && EvalJson.isNull(b);
        }
        return a.isTextual() && b.isTextual() && a.textValue().equals(b.textValue());
    }
}
