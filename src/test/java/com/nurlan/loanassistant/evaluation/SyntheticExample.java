package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;

/**
 * Hand-written SYNTHETIC observations and assessments. They exist only to exercise state handling and reporting and are
 * labelled as synthetic in every artifact; they are never provider output and never evidence of OpenAI quality.
 */
final class SyntheticExample {
    static final String RUN_ID = "5a5e0000-0000-4000-8000-000000000025";
    static final String LABEL = "SYNTHETIC - hand-written illustration, NOT OpenAI output";

    private SyntheticExample() {
    }

    // ---- JSON builders (also used by tests) ----

    static ObjectNode header(Corpus corpus, String runId) {
        ObjectNode r = EvalJson.MAPPER.createObjectNode();
        r.put("schemaVersion", ObservationSet.SCHEMA);
        r.put("runId", runId);
        r.put("corpusVersion", corpus.version);
        r.put("corpusHash", corpus.hash);
        r.put("origin", "SYNTHETIC");
        r.put("label", LABEL);
        r.putArray("observations");
        return r;
    }

    static ObjectNode src(String quote) {
        ObjectNode c = EvalJson.MAPPER.createObjectNode();
        c.put("origin", "SOURCE_TEXT");
        c.putNull("round");
        c.put("quote", quote);
        return c;
    }

    /** Source candidate carrying the submitted claim (amount with period, or text with null period). */
    static ObjectNode src(String quote, String submitted, String period) {
        ObjectNode c = src(quote);
        if (period != null) {
            c.put("submittedValue", new BigDecimal(submitted));
            c.put("period", period);
        } else {
            c.put("submittedValue", submitted);
        }
        return c;
    }

    static ObjectNode fact(String state, String value, String period, ObjectNode... candidates) {
        ObjectNode f = EvalJson.MAPPER.createObjectNode();
        f.put("state", state);
        if (value == null) {
            f.putNull("value");
        } else if (period != null) {
            f.put("value", new BigDecimal(value));
        } else {
            f.put("value", value);
        }
        if (period == null) {
            f.putNull("period");
        } else {
            f.put("period", period);
        }
        f.putNull("conflictDescription");
        ArrayNode c = f.putArray("candidates");
        for (ObjectNode n : candidates) {
            c.add(n);
        }
        return f;
    }

    static ObjectNode facts(ObjectNode revenue, ObjectNode expenses, ObjectNode obligations, ObjectNode source) {
        ObjectNode f = EvalJson.MAPPER.createObjectNode();
        f.set("MONTHLY_REVENUE", revenue);
        f.set("OPERATING_EXPENSES", expenses);
        f.set("EXISTING_OBLIGATION_PAYMENTS", obligations);
        f.set("REPAYMENT_SOURCE", source);
        return f;
    }

    static ObjectNode obs(ObjectNode root, String sid, String stage, int seq, int attempt, String outcome) {
        ObjectNode o = ((ArrayNode) root.get("observations")).addObject();
        o.put("scenarioId", sid);
        o.put("stage", stage);
        o.put("sequence", seq);
        o.put("attempt", attempt);
        o.put("outcome", outcome);
        return o;
    }

    static ObjectNode extraction(ObjectNode root, String sid, ObjectNode facts, String question) {
        ObjectNode d = obs(root, sid, "EXTRACTION", 0, 1, "SUCCEEDED").putObject("data");
        d.set("proposedFacts", facts.deepCopy());
        d.put("sufficient", question == null);
        if (question == null) {
            d.putNull("question");
        } else {
            d.put("question", question);
        }
        return d;
    }

    static ObjectNode bankRound(ObjectNode root, String sid, int round, String asked, String bankId, String answer,
                                ObjectNode facts, String next, boolean sufficient) {
        ObjectNode d = obs(root, sid, "CLARIFICATION", round, 1, "SUCCEEDED").putObject("data");
        d.put("questionAsked", asked);
        ObjectNode a = d.putObject("answer");
        a.put("source", "FACT_BANK");
        a.put("factBankId", bankId);
        d.put("answerText", answer);
        d.set("proposedFacts", facts.deepCopy());
        d.put("sufficient", sufficient);
        if (next == null) {
            d.putNull("nextQuestion");
        } else {
            d.put("nextQuestion", next);
        }
        return d;
    }

    static void confirmation(ObjectNode root, String sid, ObjectNode proposed, ObjectNode confirmed, String... edited) {
        ObjectNode d = obs(root, sid, "CONFIRMATION", 0, 1, "SUCCEEDED").putObject("data");
        d.put("humanActor", "Synthetic example human (fictional)");
        d.put("explicitHumanAction", true);
        d.set("proposedFacts", proposed.deepCopy());
        d.set("confirmedFacts", confirmed.deepCopy());
        ArrayNode e = d.putArray("editedFacts");
        for (String s : edited) {
            e.add(s);
        }
    }

    static ObjectNode analysis(ObjectNode root, String sid, ObjectNode confirmed, String verdict, String... missingRefs) {
        ObjectNode d = obs(root, sid, "ANALYSIS", 0, 1, "SUCCEEDED").putObject("data");
        d.set("analyzedFacts", confirmed.deepCopy());
        ObjectNode r = d.putObject("report");
        r.put("verdict", verdict);
        r.put("summary", "Synthetic placeholder summary; not model output.");
        r.putArray("stopFactors");
        ArrayNode m = r.putArray("missingInformationRefs");
        for (String s : missingRefs) {
            m.add(s);
        }
        r.putArray("contradictionRefs");
        r.putArray("riskFactorRefs");
        return r;
    }

    // ---- the three illustrative scenarios ----

    static ObjectNode s01Facts() {
        return facts(
                fact("KNOWN", "900000", "MONTH", src("Выручка в среднем 900000 рублей в месяц", "900000", "MONTH")),
                fact("KNOWN", "600000", "MONTH", src("Операционные расходы составляют 600000 рублей в месяц", "600000", "MONTH")),
                fact("KNOWN", "30000", "MONTH", src("плачу 30000 рублей в месяц", "30000", "MONTH")),
                fact("KNOWN", "Погашение из текущей выручки пекарни", null,
                        src("из текущей выручки пекарни", "Погашение из текущей выручки пекарни", null)));
    }

    static ObjectNode s04Facts() {
        return facts(
                fact("KNOWN", "750000", "MONTH", src("Выручка 750000 рублей в месяц", "750000", "MONTH")),
                fact("KNOWN", "500000", "MONTH", src("Расходы 500000 рублей в месяц", "500000", "MONTH")),
                fact("UNKNOWN", null, null),
                fact("KNOWN", "Погашение из выручки", null, src("из выручки", "Погашение из выручки", null)));
    }

    static ObjectNode s10Facts() {
        return facts(
                fact("KNOWN", "50000", "MONTH", src("Выручка 50000 рублей в месяц", "50000", "MONTH")),
                fact("KNOWN", "30000", "MONTH", src("Расходы 30000 рублей в месяц", "30000", "MONTH")),
                fact("NONE", null, null, src("кредитов у меня нет")),
                fact("KNOWN", "Только текущая выручка склада", null,
                        src("только из текущей выручки склада", "Только текущая выручка склада", null)));
    }

    static ObjectNode build(Corpus corpus, String runId) {
        ObjectNode root = header(corpus, runId);
        // S01: complete chain, no clarification.
        extraction(root, "S01", s01Facts(), null);
        confirmation(root, "S01", s01Facts(), s01Facts());
        analysis(root, "S01", s01Facts(), "RECOMMEND_FOR_REVIEW");
        // S04: one clarification round answered from the fact bank; payment stays unknown.
        String q = "Каков размер ежемесячного платежа по действующему кредиту?";
        extraction(root, "S04", s04Facts(), q);
        bankRound(root, "S04", 1, q, "S04-A1", "Размер ежемесячного платежа по кредиту назвать не могу, договор сейчас недоступен.",
                s04Facts(), null, true);
        confirmation(root, "S04", s04Facts(), s04Facts());
        analysis(root, "S04", s04Facts(), "INSUFFICIENT_INFORMATION", "/confirmation/facts/existingObligationPayments");
        // S10: analysis ended in a technical failure; that is not a credit verdict.
        extraction(root, "S10", s10Facts(), null);
        confirmation(root, "S10", s10Facts(), s10Facts());
        ObjectNode t = obs(root, "S10", "ANALYSIS", 0, 1, "TECHNICAL_ERROR");
        t.put("technicalErrorKind", "TIMEOUT_CONNECTION");
        return root;
    }

    static ObjectNode assessments(Corpus corpus, String runId) {
        ObjectNode r = EvalJson.MAPPER.createObjectNode();
        r.put("schemaVersion", AssessmentSet.SCHEMA);
        r.put("runId", runId);
        r.put("corpusVersion", corpus.version);
        r.put("corpusHash", corpus.hash);
        ArrayNode a = r.putArray("assessments");
        assessment(a, "S01", "GROUNDING", "PASS", "Illustration only: quotes are verbatim fragments of the fictional source.", "EXTRACTION", 0);
        assessment(a, "S01", "STATE_SEMANTICS", "PASS", "Illustration only: all four facts are KNOWN as the corpus expects.", "EXTRACTION", 0);
        assessment(a, "S04", "VALUE_MEANING", "FAIL", "Illustration of the FAIL state; synthetic data, no real model was judged.", "EXTRACTION", 0);
        return r;
    }

    private static void assessment(ArrayNode a, String sid, String cid, String state, String reason, String stage, int seq) {
        ObjectNode n = a.addObject();
        n.put("scenarioId", sid);
        n.put("criterionId", cid);
        n.put("state", state);
        ObjectNode who = n.putObject("assessor");
        who.put("name", "Example Reviewer (fictional human)");
        who.put("role", "Illustration of the assessment format");
        n.put("assessedAt", "2026-11-18T10:00:00Z");
        n.put("reason", reason);
        ObjectNode ev = n.putArray("evidence").addObject();
        ev.put("stage", stage);
        ev.put("sequence", seq);
        ev.put("note", "Synthetic observation " + sid + "/" + stage + "/" + seq);
    }

    static JsonNode parseNode(ObjectNode n) {
        return EvalJson.parse(EvalJson.write(n), "synthetic");
    }
}
