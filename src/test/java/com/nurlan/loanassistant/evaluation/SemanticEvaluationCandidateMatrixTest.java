package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Matrix of candidate/state examples checked against the production rules in FactDialogueResponseValidator
 * (candidates + validateState). Valid cases must be accepted, invalid cases rejected with the stated reason.
 * Offline test data only.
 */
class SemanticEvaluationCandidateMatrixTest {
    static final String RUN = SyntheticExample.RUN_ID;
    // Verbatim fragments of the S04 description.
    static final String Q1 = "Остаток долга по действующему кредиту на оборудование — 1200000 рублей";
    static final String Q2 = "Ежемесячный платёж по этому кредиту мне сейчас неизвестен";
    static final String R1 = "Выручка 750000 рублей в месяц";
    static final String R2 = "Расходы 500000 рублей в месяц";
    static final String OBL = "EXISTING_OBLIGATION_PAYMENTS";
    static final String REV = "MONTHLY_REVENUE";
    static final String SRC = "REPAYMENT_SOURCE";

    final Corpus corpus = Corpus.load(SemanticEvaluationCorpusTest.CORPUS);

    static ObjectNode cand(String quote, Object submitted, String period) {
        ObjectNode c = SyntheticExample.src(quote);
        if (submitted instanceof BigDecimal b) {
            c.put("submittedValue", b);
        } else if (submitted instanceof String s) {
            c.put("submittedValue", s);
        }
        if (period != null) {
            c.put("period", period);
        }
        return c;
    }

    static BigDecimal n(String v) {
        return new BigDecimal(v);
    }

    static ObjectNode node(String state, Object value, String period, String description, ObjectNode... cands) {
        ObjectNode f = EvalJson.MAPPER.createObjectNode();
        f.put("state", state);
        if (value instanceof BigDecimal b) {
            f.put("value", b);
        } else if (value instanceof String s) {
            f.put("value", s);
        } else {
            f.putNull("value");
        }
        if (period == null) {
            f.putNull("period");
        } else {
            f.put("period", period);
        }
        if (description == null) {
            f.putNull("conflictDescription");
        } else {
            f.put("conflictDescription", description);
        }
        ArrayNode a = f.putArray("candidates");
        for (ObjectNode c : cands) {
            a.add(c);
        }
        return f;
    }

    /** Parses an S04 extraction observation in which one fact is replaced; returns the problems or null if accepted. */
    String problems(String fact, ObjectNode replacement) {
        ObjectNode root = SyntheticExample.header(corpus, RUN);
        ObjectNode facts = SyntheticExample.s04Facts();
        facts.set(fact, replacement);
        SyntheticExample.extraction(root, "S04", facts, "Уточняющий вопрос?");
        try {
            ObservationSet.parse(corpus, RUN, EvalJson.parse(EvalJson.write(root), "matrix"));
            return null;
        } catch (EvalException e) {
            return String.join("\n", e.problems());
        }
    }

    void valid(String label, String fact, ObjectNode replacement) {
        assertThat(problems(fact, replacement)).as("valid: " + label).isNull();
    }

    void invalid(String label, String fact, ObjectNode replacement, String fragment) {
        assertThat(problems(fact, replacement)).as("invalid: " + label).isNotNull().contains(fragment);
    }

    static final String CONFLICT_RULE = "incompatible claims under the production rule";
    static final String HIDE = "cannot hide incompatible money claims";

    @Test
    void unknownAcceptsProductionValidMoneyEvidence() {
        valid("textual / foreign-currency wording without period", OBL,
                node("UNKNOWN", null, null, null, cand(Q1, "1200000 USD", null)));
        valid("numeric value without a period", OBL, node("UNKNOWN", null, null, null, cand(Q1, n("1200000"), null)));
        valid("numeric with period and no other claim", OBL, node("UNKNOWN", null, null, null, cand(Q1, n("1200000"), "MONTH")));
        valid("different numbers with different periods", OBL, node("UNKNOWN", null, null, null,
                cand(Q1, n("100000"), "MONTH"), cand(Q2, n("1200000"), "YEAR")));
        valid("different numbers where one period is missing", OBL, node("UNKNOWN", null, null, null,
                cand(Q1, n("100000"), "MONTH"), cand(Q2, n("1200000"), null)));
        valid("numeric versus text", OBL, node("UNKNOWN", null, null, null,
                cand(Q1, n("1200000"), null), cand(Q2, "около миллиона", null)));
        valid("absence versus a positive number without a stated period", OBL, node("UNKNOWN", null, null, null,
                cand(Q1, null, null), cand(Q2, n("45000"), null)));
        valid("same value with differing trailing zeros", OBL, node("UNKNOWN", null, null, null,
                cand(Q1, n("45000"), "MONTH"), cand(Q2, n("45000.00"), "MONTH")));
        valid("revenue: textual evidence", REV, node("UNKNOWN", null, null, null, cand(R1, "750 тысяч USD", null)));
        valid("revenue: absence versus payment is not a conflict (NONE not allowed)", REV, node("UNKNOWN", null, null, null,
                cand(R1, null, null), cand(R2, n("500000"), "MONTH")));
    }

    @Test
    void unknownStillCannotHideAProductionIncompatibility() {
        invalid("two numbers, same period", OBL, node("UNKNOWN", null, null, null,
                cand(Q1, n("100000"), "MONTH"), cand(Q2, n("1200000"), "MONTH")), HIDE);
        invalid("explicit absence versus a positive payment with a period", OBL, node("UNKNOWN", null, null, null,
                cand(Q1, null, null), cand(Q2, n("45000"), "MONTH")), HIDE);
        invalid("revenue: two numbers, same period", REV, node("UNKNOWN", null, null, null,
                cand(R1, n("750000"), "MONTH"), cand(R2, n("500000"), "MONTH")), HIDE);
    }

    @Test
    void conflictFollowsTheProductionPairwiseRule() {
        valid("same period, different numbers", OBL, node("CONFLICT", null, null, "Two payments",
                cand(Q1, n("100000"), "MONTH"), cand(Q2, n("120000"), "MONTH")));
        valid("explicit absence versus a positive payment with a period (NONE permitted)", OBL,
                node("CONFLICT", null, null, "Absence vs payment", cand(Q1, null, null), cand(Q2, n("45000"), "MONTH")));
        valid("revenue: same period, different numbers", REV, node("CONFLICT", null, null, "Two revenues",
                cand(R1, n("750000"), "MONTH"), cand(R2, n("500000"), "MONTH")));
        invalid("different periods alone", OBL, node("CONFLICT", null, null, "Periods differ",
                cand(Q1, n("100000"), "MONTH"), cand(Q2, n("1200000"), "YEAR")), CONFLICT_RULE);
        invalid("numeric versus text", OBL, node("CONFLICT", null, null, "Number vs text",
                cand(Q1, n("1200000"), "MONTH"), cand(Q2, "около миллиона", null)), CONFLICT_RULE);
        invalid("different numbers, periods missing", OBL, node("CONFLICT", null, null, "No periods",
                cand(Q1, n("100000"), null), cand(Q2, n("120000"), null)), CONFLICT_RULE);
        invalid("identical claims differing only in quote", OBL, node("CONFLICT", null, null, "Same claim",
                cand(Q1, n("100000"), "MONTH"), cand(Q2, n("100000.00"), "MONTH")), CONFLICT_RULE);
        invalid("absence versus a payment without a period", OBL, node("CONFLICT", null, null, "No period",
                cand(Q1, null, null), cand(Q2, n("45000"), null)), CONFLICT_RULE);
        invalid("absence versus a zero payment", OBL, node("CONFLICT", null, null, "Zero",
                cand(Q1, null, null), cand(Q2, n("0"), "MONTH")), CONFLICT_RULE);
        invalid("revenue: absence versus payment (NONE not allowed)", REV, node("CONFLICT", null, null, "Absence",
                cand(R1, null, null), cand(R2, n("500000"), "MONTH")), CONFLICT_RULE);
        invalid("a single candidate", OBL, node("CONFLICT", null, null, "One", cand(Q1, n("1"), "MONTH")), CONFLICT_RULE);
    }

    @Test
    void textFactConflictFollowsTheProductionTextRule() {
        valid("two different texts", SRC, node("CONFLICT", null, null, "Two sources",
                cand("из выручки", "Из выручки", null), cand("Погашать новый кредит планируем из выручки", "Из залога", null)));
        valid("explicit null versus a text", SRC, node("CONFLICT", null, null, "Absence vs text",
                cand("из выручки", null, null), cand("Погашать новый кредит планируем из выручки", "Из выручки", null)));
        invalid("texts equal after trim and case folding", SRC, node("CONFLICT", null, null, "Same text",
                cand("из выручки", " ИЗ ВЫРУЧКИ ", null), cand("Погашать новый кредит планируем из выручки", "из выручки", null)), CONFLICT_RULE);
        valid("unknown text with differing texts is not hidden-conflict checked (production)", SRC,
                node("UNKNOWN", null, null, null, cand("из выручки", "Из выручки", null),
                        cand("Погашать новый кредит планируем из выручки", "Из залога", null)));
        invalid("a text fact cannot carry a number", SRC, node("UNKNOWN", null, null, null, cand("из выручки", n("5"), null)),
                "text fact candidate cannot carry a number");
        invalid("a text fact cannot carry a period", SRC, node("UNKNOWN", null, null, null, cand("из выручки", "Из выручки", "MONTH")),
                "only a money fact may carry");
    }

    @Test
    void knownAndNoneKeepTheirExactProductionConstraints() {
        valid("KNOWN: exact number and period supported by every candidate", OBL,
                node("KNOWN", n("45000"), "MONTH", null, cand(Q1, n("45000.00"), "MONTH")));
        invalid("KNOWN: a textual candidate cannot support a numeric value", OBL,
                node("KNOWN", n("45000"), "MONTH", null, cand(Q1, "45000 USD", null)), "must support the canonical value and period");
        invalid("KNOWN: a candidate without a period cannot support a monthly value", OBL,
                node("KNOWN", n("45000"), "MONTH", null, cand(Q1, n("45000"), null)), "must support the canonical value and period");
        invalid("KNOWN: every candidate must support, not just one", OBL,
                node("KNOWN", n("45000"), "MONTH", null, cand(Q1, n("45000"), "MONTH"), cand(Q2, n("46000"), "MONTH")),
                "must support the canonical value and period");
        valid("NONE: null/null candidates", OBL, node("NONE", null, null, null, cand(Q1, null, null)));
        invalid("NONE: a numeric candidate", OBL, node("NONE", null, null, null, cand(Q1, n("5"), "MONTH")),
                "NONE candidates carry a null submittedValue");
        invalid("NONE: a textual candidate", OBL, node("NONE", null, null, null, cand(Q1, "нет", null)),
                "NONE candidates carry a null submittedValue");
        invalid("NONE: no candidates", OBL, node("NONE", null, null, null), "needs at least one supporting candidate");
        invalid("a candidate period needs a submitted value", OBL, node("UNKNOWN", null, null, null, cand(Q1, null, "MONTH")),
                "a candidate period needs a submittedValue");
    }

}
