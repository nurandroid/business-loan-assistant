package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import static com.nurlan.loanassistant.ai.BusinessFacts.*;
import static com.nurlan.loanassistant.ai.DialogueValidationReason.*;

/** Mechanical shape/provenance/claim checks cannot establish semantic truth. */
final class FactDialogueResponseValidator {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /** Internal carrier of an allowlisted reason only: no message, cause or stack, never leaves this class. */
    private static final class Rejected extends RuntimeException {
        private final DialogueValidationReason reason;
        Rejected(DialogueValidationReason reason) { super(null, null, false, false); this.reason = reason; }
    }

    static FactDialogueResult validate(String json, FactDialogueInput input, ExtractionMetadata metadata) {
        return validate(json, input, metadata, DialogueOutputCapture.disabled());
    }

    static FactDialogueResult validate(String json, FactDialogueInput input, ExtractionMetadata metadata,
                                       DialogueOutputCapture capture) {
        try {
            require(SHAPE, json != null);
            require(TEXT_BOUNDS, json.length() <= 262144);
            JsonNode envelope;
            try { envelope = JSON.readTree(json); }
            catch (JsonProcessingException syntax) { throw new Rejected(JSON_SYNTAX); }
            fields(envelope,"capacityExceeded","result");
            require(SHAPE, envelope.get("capacityExceeded").isBoolean());
            if(envelope.get("capacityExceeded").booleanValue()) {
                require(SHAPE, envelope.get("result").isNull());
                throw ExtractionException.dialogueCapacity(metadata);
            }
            JsonNode proposal=envelope.get("result");
            boolean sufficient=false;
            FactModelResult.Question question=null;
            if(input.contract()==FactDialogueContract.FACTS_ONLY) {
                // V12 contract: the provider supplies facts only. Any question or readiness field is an extra field.
                fields(proposal,"facts");
            } else {
                fields(proposal,"facts","question","sufficient");
                require(SHAPE, proposal.get("sufficient").isBoolean());
                sufficient=proposal.get("sufficient").booleanValue();
                JsonNode q=proposal.get("question");
                if(!q.isNull()) {
                    fields(q,"text"); require(SHAPE, q.get("text").isTextual());
                    safeText(q.get("text").textValue(),2000);
                    require(TEXT_BOUNDS, !q.get("text").textValue().strip().isEmpty());
                    question=new FactModelResult.Question(q.get("text").textValue());
                }
                if(input.expectedRound()==5) require(QUESTION_AT_ROUND_LIMIT, question==null);
                else {
                    require(SUFFICIENT_WITH_QUESTION, !(sufficient && question!=null));
                    require(INSUFFICIENT_WITHOUT_QUESTION, sufficient || question!=null);
                }
            }
            JsonNode root=proposal.get("facts");
            // Structural checks mirror business-facts-schema-v1.json, independently of provider enforcement.
            fields(root, "monthlyRevenue", "operatingExpenses", "existingObligationPayments", "repaymentSource");
            var revenue = money(root.get("monthlyRevenue"), input, true, false);
            var expenses = money(root.get("operatingExpenses"), input, false, false);
            var obligations = money(root.get("existingObligationPayments"), input, false, true);
            var source = text(root.get("repaymentSource"), input);
            // This validates the adapter's proposal: sufficient means "ready to end clarification";
            // UNKNOWN may remain, but the adapter cannot claim sufficient=true with a CONFLICT. After
            // validation, the V12 planner may publish a terminal summary with an exhausted CONFLICT;
            // that server-normalized result keeps sufficient=false and has no next question.
            if(sufficient) for(State state:List.of(revenue.state(),expenses.state(),obligations.state(),source.state()))
                require(SUFFICIENT_WITH_CONFLICT, state!=State.CONFLICT);
            return new FactDialogueResult(new FactModelResult(new BusinessFacts(revenue,expenses,obligations,source),question,sufficient),metadata);
        } catch (ExtractionException safe) {
            // The capacity envelope is an INVALID_RESPONSE that reached validation: captured like any other rejection.
            if (safe.kind() == ExtractionException.Kind.INVALID_RESPONSE) capture.captureRejected(json, input, safe.reason());
            throw safe;
        } catch (Rejected rejected) {
            capture.captureRejected(json, input, rejected.reason);
            throw ExtractionException.invalidDialogue(metadata, rejected.reason);
        } catch (Exception ignored) {
            // Unexpected failure: bounded fallback, the original type/message/cause is never retained.
            capture.captureRejected(json, input, UNCLASSIFIED);
            throw ExtractionException.invalidDialogue(metadata, UNCLASSIFIED);
        }
    }

    private static MonetaryFact money(JsonNode node, FactDialogueInput input, boolean monthly, boolean allowsNone) {
        fields(node, "state", "value", "period", "candidates", "conflictDescription");
        State state = state(node.get("state"));
        Object value = value(node.get("value"));
        require(SHAPE, value == null || value instanceof BigDecimal);
        Period period = period(node.get("period"));
        var candidates = candidates(node.get("candidates"), input, false);
        String description = description(node.get("conflictDescription"));
        validateState(state, value, period, candidates, description, false, allowsNone);
        if (state == State.KNOWN && monthly) require(VALUE_OR_PERIOD, period == Period.MONTH);
        return new MonetaryFact(state, (BigDecimal) value, period, candidates, description);
    }

    private static TextFact text(JsonNode node, FactDialogueInput input) {
        fields(node, "state", "value", "candidates", "conflictDescription");
        State state = state(node.get("state"));
        Object value = value(node.get("value"));
        require(SHAPE, value == null || value instanceof String);
        var candidates = candidates(node.get("candidates"), input, true);
        String description = description(node.get("conflictDescription"));
        validateState(state, value, null, candidates, description, true, true);
        return new TextFact(state, (String) value, candidates, description);
    }

    private static List<Candidate> candidates(JsonNode array, FactDialogueInput input, boolean text) {
        require(SHAPE, array.isArray());
        require(CAPACITY, array.size() <= 16);
        List<Candidate> result = new ArrayList<>();
        for (JsonNode node : array) {
            fields(node,"origin","round","quote","submittedValue","period");
            require(SHAPE, node.get("origin").isTextual());
            Origin origin=origin(node.get("origin").textValue());
            require(PROVENANCE, origin!=Origin.USER_EDIT);
            Integer round=null;
            String evidence=input.businessDescription();
            if(origin==Origin.USER_ANSWER) {
                require(SHAPE, node.get("round").isIntegralNumber() && node.get("round").canConvertToInt());
                round=node.get("round").intValue();
                require(PROVENANCE, round>=1 && round<=input.expectedRound());
                evidence=input.history().get(round-1).answer();
            } else require(PROVENANCE, node.get("round").isNull());
            require(SHAPE, node.get("quote").isTextual());
            String quote = node.get("quote").textValue();
            safeText(quote, 256);
            // Membership of the quote in the referenced source/accepted answer.
            require(CITATION_MEMBERSHIP, evidence.contains(quote));
            Object value = value(node.get("submittedValue"));
            Period period = period(node.get("period"));
            if (text) require(VALUE_OR_PERIOD, !(value instanceof BigDecimal) && period == null);
            if (value == null) require(VALUE_OR_PERIOD, period == null);
            // Unresolved monetary wording (e.g. USD) remains a string, never becomes RUB.
            Candidate candidate = new Candidate(origin, input.dataVersion(), input.attemptId(),
                    round, quote, value, period);
            require(DUPLICATE_CANDIDATE, result.stream().noneMatch(existing -> sameCandidate(existing, candidate)));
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
        require(FACT_STATE, (state == State.CONFLICT) == (description != null));
        if (state == State.KNOWN) {
            require(FACT_STATE, value != null && (text || period != null) && !candidates.isEmpty());
            for (Candidate c : candidates) require(VALUE_OR_PERIOD, same(value, c.submittedValue()) && period == c.period());
        } else {
            require(FACT_STATE, value == null && period == null);
        }
        if (state == State.NONE) {
            require(FACT_STATE, allowsNone && !candidates.isEmpty());
            for (Candidate c : candidates) require(FACT_STATE, c.submittedValue() == null && c.period() == null);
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
        if (state == State.CONFLICT) require(FACT_STATE, candidates.size() >= 2 && incompatible);
        // Unresolved text candidates may describe compatible sources or currencies; Java cannot prove semantics.
        if (!text && state != State.CONFLICT) require(FACT_STATE, !incompatible);
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof BigDecimal x && b instanceof BigDecimal y) return x.compareTo(y) == 0;
        if (a instanceof String x && b instanceof String y) return x.strip().equalsIgnoreCase(y.strip());
        return a == b;
    }

    private static State state(JsonNode node) {
        require(SHAPE, node.isTextual());
        try { return State.valueOf(node.textValue()); } catch (IllegalArgumentException e) { throw new Rejected(SHAPE); }
    }

    private static Origin origin(String name) {
        try { return Origin.valueOf(name); } catch (IllegalArgumentException e) { throw new Rejected(SHAPE); }
    }

    private static Period period(JsonNode node) {
        if (node.isNull()) return null;
        require(SHAPE, node.isTextual());
        try { return Period.valueOf(node.textValue()); } catch (IllegalArgumentException e) { throw new Rejected(SHAPE); }
    }

    private static Object value(JsonNode node) {
        if (node.isNull()) return null;
        if (node.isNumber()) {
            BigDecimal value = node.decimalValue();
            require(VALUE_OR_PERIOD, value.signum() >= 0 && value.stripTrailingZeros().scale() <= 2);
            return value;
        }
        require(SHAPE, node.isTextual());
        safeText(node.textValue(), 256);
        return node.textValue();
    }

    private static String description(JsonNode node) {
        if (node.isNull()) return null;
        require(SHAPE, node.isTextual());
        safeText(node.textValue(), 512);
        return node.textValue();
    }

    static void safeText(String value, int max) {
        require(TEXT_BOUNDS, value != null && !value.isBlank() && value.length() <= max);
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            require(TEXT_BOUNDS, ch != 0);
            if (Character.isHighSurrogate(ch)) {
                require(TEXT_BOUNDS, ++i < value.length() && Character.isLowSurrogate(value.charAt(i)));
            } else require(TEXT_BOUNDS, !Character.isLowSurrogate(ch));
        }
    }

    private static void fields(JsonNode node, String... names) {
        require(SHAPE, node != null && node.isObject() && node.size() == names.length);
        for (String name : names) require(SHAPE, node.has(name));
    }

    private static void require(DialogueValidationReason reason, boolean valid) { if (!valid) throw new Rejected(reason); }
}
