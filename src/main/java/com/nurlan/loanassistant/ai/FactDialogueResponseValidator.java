package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import static com.nurlan.loanassistant.ai.BusinessFacts.*;

/** Mechanical shape/provenance/claim checks cannot establish semantic truth. */
final class FactDialogueResponseValidator {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    static FactDialogueResult validate(String json, FactDialogueInput input, ExtractionMetadata metadata) {
        try {
            require(json != null && json.length() <= 262144);
            JsonNode envelope = JSON.readTree(json);
            fields(envelope,"capacityExceeded","result");
            require(envelope.get("capacityExceeded").isBoolean());
            if(envelope.get("capacityExceeded").booleanValue()) {
                require(envelope.get("result").isNull());
                throw ExtractionException.capacity(metadata);
            }
            JsonNode proposal=envelope.get("result");
            fields(proposal,"facts","question","sufficient");
            require(proposal.get("sufficient").isBoolean());
            boolean sufficient=proposal.get("sufficient").booleanValue();
            FactModelResult.Question question=null;
            JsonNode q=proposal.get("question");
            if(!q.isNull()) {
                fields(q,"text"); require(q.get("text").isTextual());
                safeText(q.get("text").textValue(),2000);
                require(!q.get("text").textValue().strip().isEmpty());
                question=new FactModelResult.Question(q.get("text").textValue());
            }
            require(input.expectedRound()==5 ? question==null : sufficient==(question==null));
            JsonNode root=proposal.get("facts");
            // Structural checks mirror business-facts-schema-v1.json, independently of provider enforcement.
            fields(root, "monthlyRevenue", "operatingExpenses", "existingObligationPayments", "repaymentSource");
            var revenue = money(root.get("monthlyRevenue"), input, true, false);
            var expenses = money(root.get("operatingExpenses"), input, false, false);
            var obligations = money(root.get("existingObligationPayments"), input, false, true);
            var source = text(root.get("repaymentSource"), input);
            // sufficient means "ready to end the clarification and hand the collected facts to the
            // person for review". It does not mean the financial data suffice for a positive analysis,
            // so UNKNOWN may end the dialogue. An unresolved CONFLICT may not end it early; a conflicting
            // summary is still published without a decision only at the round-five limit.
            if(sufficient) for(State state:List.of(revenue.state(),expenses.state(),obligations.state(),source.state()))
                require(state!=State.CONFLICT);
            return new FactDialogueResult(new FactModelResult(new BusinessFacts(revenue,expenses,obligations,source),question,sufficient),metadata);
        } catch (ExtractionException safe) { throw safe;
        } catch (Exception ignored) {
            throw new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE, metadata, true);
        }
    }

    private static MonetaryFact money(JsonNode node, FactDialogueInput input, boolean monthly, boolean allowsNone) {
        fields(node, "state", "value", "period", "candidates", "conflictDescription");
        State state = state(node.get("state"));
        Object value = value(node.get("value"));
        require(value == null || value instanceof BigDecimal);
        Period period = period(node.get("period"));
        var candidates = candidates(node.get("candidates"), input, false);
        String description = description(node.get("conflictDescription"));
        validateState(state, value, period, candidates, description, false, allowsNone);
        if (state == State.KNOWN && monthly) require(period == Period.MONTH);
        return new MonetaryFact(state, (BigDecimal) value, period, candidates, description);
    }

    private static TextFact text(JsonNode node, FactDialogueInput input) {
        fields(node, "state", "value", "candidates", "conflictDescription");
        State state = state(node.get("state"));
        Object value = value(node.get("value"));
        require(value == null || value instanceof String);
        var candidates = candidates(node.get("candidates"), input, true);
        String description = description(node.get("conflictDescription"));
        validateState(state, value, null, candidates, description, true, true);
        return new TextFact(state, (String) value, candidates, description);
    }

    private static List<Candidate> candidates(JsonNode array, FactDialogueInput input, boolean text) {
        require(array.isArray() && array.size() <= 16);
        List<Candidate> result = new ArrayList<>();
        for (JsonNode node : array) {
            fields(node,"origin","round","quote","submittedValue","period");
            require(node.get("origin").isTextual());
            Origin origin=Origin.valueOf(node.get("origin").textValue());
            require(origin!=Origin.USER_EDIT);
            Integer round=null;
            String evidence=input.businessDescription();
            if(origin==Origin.USER_ANSWER) {
                require(node.get("round").isIntegralNumber() && node.get("round").canConvertToInt());
                round=node.get("round").intValue();
                require(round>=1 && round<=input.expectedRound());
                evidence=input.history().get(round-1).answer();
            } else require(node.get("round").isNull());
            require(node.get("quote").isTextual());
            String quote = node.get("quote").textValue();
            safeText(quote, 256);
            require(evidence.contains(quote));
            Object value = value(node.get("submittedValue"));
            Period period = period(node.get("period"));
            if (text) require(!(value instanceof BigDecimal) && period == null);
            if (value == null) require(period == null);
            // Unresolved monetary wording (e.g. USD) remains a string, never becomes RUB.
            Candidate candidate = new Candidate(origin, input.dataVersion(), input.attemptId(),
                    round, quote, value, period);
            require(result.stream().noneMatch(existing -> sameCandidate(existing, candidate)));
            result.add(candidate);
        }
        return result;
    }

    /** JSON Schema uniqueItems compares numbers by value, while all other candidate fields remain exact. */
    private static boolean sameCandidate(Candidate a, Candidate b) {
        boolean equalValue = a.submittedValue() instanceof BigDecimal x && b.submittedValue() instanceof BigDecimal y
                ? x.compareTo(y) == 0 : Objects.equals(a.submittedValue(), b.submittedValue());
        return equalValue && a.origin() == b.origin() && a.dataVersion() == b.dataVersion()
                && Objects.equals(a.attemptId(), b.attemptId()) && Objects.equals(a.round(), b.round())
                && Objects.equals(a.quote(), b.quote()) && a.period() == b.period();
    }

    // Subject checks beyond JSON Schema: canonical state, compatible claims, trusted source links.
    private static void validateState(State state, Object value, Period period, List<Candidate> candidates,
                                      String description, boolean text, boolean allowsNone) {
        require((state == State.CONFLICT) == (description != null));
        if (state == State.KNOWN) {
            require(value != null && (text || period != null) && !candidates.isEmpty());
            for (Candidate c : candidates) require(same(value, c.submittedValue()) && period == c.period());
        } else {
            require(value == null && period == null);
        }
        if (state == State.NONE) {
            require(allowsNone && !candidates.isEmpty());
            for (Candidate c : candidates) require(c.submittedValue() == null && c.period() == null);
        }
        boolean incompatible = false;
        for (Candidate a : candidates) for (Candidate b : candidates) {
            // A changed quote, trailing zero or period alone cannot fake a second claim.
            if (text && a.period() == b.period() && !same(a.submittedValue(), b.submittedValue()))
                incompatible = true;
            if (!text && a.submittedValue() instanceof BigDecimal x && b.submittedValue() instanceof BigDecimal y
                    && a.period() != null && a.period() == b.period() && x.compareTo(y) != 0)
                incompatible = true;
            // Explicit absence conflicts with a positive payment, even though absence has no period.
            if (!text && allowsNone && a.submittedValue() == null
                    && b.submittedValue() instanceof BigDecimal y && y.signum() > 0 && b.period() != null)
                incompatible = true;
        }
        if (state == State.CONFLICT) require(candidates.size() >= 2 && incompatible);
        // Unresolved text candidates may describe compatible sources or currencies; Java cannot prove semantics.
        if (!text && state != State.CONFLICT) require(!incompatible);
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof BigDecimal x && b instanceof BigDecimal y) return x.compareTo(y) == 0;
        if (a instanceof String x && b instanceof String y) return x.strip().equalsIgnoreCase(y.strip());
        return a == b;
    }

    private static State state(JsonNode node) {
        require(node.isTextual());
        return State.valueOf(node.textValue());
    }

    private static Period period(JsonNode node) {
        if (node.isNull()) return null;
        require(node.isTextual());
        return Period.valueOf(node.textValue());
    }

    private static Object value(JsonNode node) {
        if (node.isNull()) return null;
        if (node.isNumber()) {
            BigDecimal value = node.decimalValue();
            require(value.signum() >= 0 && value.stripTrailingZeros().scale() <= 2);
            return value;
        }
        require(node.isTextual());
        safeText(node.textValue(), 256);
        return node.textValue();
    }

    private static String description(JsonNode node) {
        if (node.isNull()) return null;
        require(node.isTextual());
        safeText(node.textValue(), 512);
        return node.textValue();
    }

    static void safeText(String value, int max) {
        require(value != null && !value.isBlank() && value.length() <= max);
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            require(ch != 0);
            if (Character.isHighSurrogate(ch)) {
                require(++i < value.length() && Character.isLowSurrogate(value.charAt(i)));
            } else require(!Character.isLowSurrogate(ch));
        }
    }

    private static void fields(JsonNode node, String... names) {
        require(node != null && node.isObject() && node.size() == names.length);
        for (String name : names) require(node.has(name));
    }

    private static void require(boolean valid) { if (!valid) throw new IllegalArgumentException("Invalid business facts"); }
}
