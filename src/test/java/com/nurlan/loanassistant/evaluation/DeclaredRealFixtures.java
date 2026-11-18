package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * TEST DATA ONLY. Builds observations for every scenario directly from the corpus expectations so the all-scenarios
 * reporting path can be exercised offline in the "declared real" mode. Nothing here is output of a model or provider;
 * it never counts as evidence of semantic quality and is labelled as a test fixture in every file it produces.
 */
final class DeclaredRealFixtures {
    static final String RUN_ID = "5a5e0000-0000-4000-8000-000000000125";
    static final String LABEL = "TEST FIXTURE - hand-built from corpus expectations, NOT real model output";
    static final String REVISION = "8dc80eed77aa10a68e0544871c8d3cecab97f487";

    private DeclaredRealFixtures() {
    }

    static ObjectNode header(Corpus corpus, String runId, String... approvedScenarios) {
        ObjectNode root = SyntheticExample.header(corpus, runId);
        root.put("origin", "REAL_OBSERVED");
        root.put("label", LABEL);
        ObjectNode auth = root.putObject("authorization");
        auth.put("approvedBy", "Test fixture approver (fictional)");
        auth.put("approvalReference", "TEST-FIXTURE-NOT-A-REAL-APPROVAL");
        auth.put("provider", "OPENAI");
        auth.put("model", "test-fixture-model");
        auth.put("spendCapUsd", new BigDecimal("1.00"));
        ArrayNode a = auth.putArray("approvedScenarios");
        for (String s : approvedScenarios) {
            a.add(s);
        }
        return root;
    }

    /** Adds the required REAL metadata to every observation (test values only). */
    static void finish(ObjectNode root) {
        for (JsonNode o : root.get("observations")) {
            ObjectNode m = ((ObjectNode) o).putObject("metadata");
            m.put("sourceRevision", REVISION);
            if (!o.path("stage").asText().equals("CONFIRMATION")) {
                m.put("provider", "OPENAI");
                m.put("model", "test-fixture-model");
            }
        }
    }

    static ObjectNode all(Corpus corpus) {
        ObjectNode root = header(corpus, RUN_ID, corpus.scenarios.keySet().toArray(new String[0]));
        for (String sid : corpus.scenarios.keySet()) {
            chain(corpus, root, sid);
        }
        finish(root);
        return root;
    }

    /** Facts exactly as the corpus expects them (candidates derived from the evidence quotes). */
    static ObjectNode facts(JsonNode set, Map<String, Integer> bankRound) {
        ObjectNode out = EvalJson.MAPPER.createObjectNode();
        for (String f : Contract.FACTS) {
            out.set(f, fact(f, set.get(f), bankRound));
        }
        return out;
    }

    private static ObjectNode fact(String name, JsonNode spec, Map<String, Integer> bankRound) {
        String state = spec.path("state").asText();
        boolean money = Contract.MONEY_FACTS.contains(name);
        ObjectNode f = EvalJson.MAPPER.createObjectNode();
        f.put("state", state);
        if (state.equals("KNOWN")) {
            if (money) {
                f.put("value", EvalJson.decimal(spec.get("value")));
                f.put("period", spec.path("period").asText());
            } else {
                f.put("value", spec.path("valueGuidance").asText());
                f.putNull("period");
            }
        } else {
            f.putNull("value");
            f.putNull("period");
        }
        f.putNull("conflictDescription");
        ArrayNode cands = f.putArray("candidates");
        JsonNode evidence = spec.path("evidence");
        if (state.equals("CONFLICT")) {
            f.put("conflictDescription", "Test fixture: two incompatible statements for the same period.");
            for (int i = 0; i < evidence.size(); i++) {
                ObjectNode c = candidate(evidence.get(i), bankRound);
                c.put("submittedValue", EvalJson.decimal(spec.path("conflictValues").get(i)));
                c.put("period", "MONTH");
                cands.add(c);
            }
        } else if (state.equals("KNOWN") || state.equals("NONE")) {
            for (JsonNode ev : evidence) {
                ObjectNode c = candidate(ev, bankRound);
                if (state.equals("KNOWN")) {
                    if (money) {
                        c.put("submittedValue", EvalJson.decimal(spec.get("value")));
                        c.put("period", spec.path("period").asText());
                    } else {
                        c.put("submittedValue", spec.path("valueGuidance").asText());
                    }
                }
                cands.add(c);
            }
        }
        return f;
    }

    private static ObjectNode candidate(JsonNode ev, Map<String, Integer> bankRound) {
        ObjectNode c = EvalJson.MAPPER.createObjectNode();
        String source = ev.path("source").asText();
        if (source.equals("SOURCE")) {
            c.put("origin", "SOURCE_TEXT");
            c.putNull("round");
        } else {
            Integer round = bankRound.get(source);
            if (round == null) {
                throw new IllegalStateException("fixture: bank answer " + source + " is not used in the dialogue");
            }
            c.put("origin", "USER_ANSWER");
            c.put("round", round);
        }
        c.put("quote", ev.path("quote").asText());
        return c;
    }

    /** Full chain (extraction, clarification rounds, confirmation, analysis) built from the corpus for one scenario. */
    static void chain(Corpus corpus, ObjectNode root, String sid) {
        JsonNode sc = corpus.scenarios.get(sid);
        JsonNode exp = sc.path("expectedFacts");
        int rounds = sc.path("clarification").path("expected").asBoolean()
                ? sc.path("clarification").path("expectedRounds").path("min").asInt() : 0;
        JsonNode bank = sc.path("factBank");
        Map<String, Integer> bankRound = new HashMap<>();
        for (int r = 1; r <= rounds; r++) {
            bankRound.putIfAbsent(bank.get((r - 1) % bank.size()).path("id").asText(), r);
        }
        ObjectNode from = facts(exp.path("fromSource"), Map.of());
        ObjectNode after = rounds == 0 ? from : facts(exp.path("afterAnswers"), bankRound);
        SyntheticExample.extraction(root, sid, from, rounds > 0 ? "Уточняющий вопрос 1?" : null);
        for (int r = 1; r <= rounds; r++) {
            JsonNode b = bank.get((r - 1) % bank.size());
            String next = r < rounds ? "Уточняющий вопрос " + (r + 1) + "?" : null;
            SyntheticExample.bankRound(root, sid, r, "Уточняющий вопрос " + r + "?", b.path("id").asText(),
                    b.path("answer").asText(), r == rounds ? after : from, next, next == null);
        }
        SyntheticExample.confirmation(root, sid, after, after);
        JsonNode branch = sc.path("confirmationBranches").get(0);
        String verdict = null;
        for (JsonNode v : sc.path("analysis").path("permittedVerdicts")) {
            if (v.path("branch").asText().equals(branch.path("id").asText())) {
                verdict = v.path("verdict").asText();
            }
        }
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (String f : Contract.FACTS) {
            if (after.path(f).path("state").asText().equals("UNKNOWN")) {
                missing.add(Contract.FACT_REF.get(f));
            }
        }
        ObjectNode report = SyntheticExample.analysis(root, sid, after, verdict, missing.toArray(new String[0]));
        ArrayNode stops = (ArrayNode) report.get("stopFactors");
        for (JsonNode kind : sc.path("analysis").path("requiredStopFactors")) {
            ObjectNode s = stops.addObject();
            s.put("kind", kind.asText());
            ArrayNode refs = s.putArray("inputRefs");
            if (kind.asText().equals("PERSONAL_CONSUMER_PURPOSE")) {
                refs.add("/application/loanPurpose");
            } else {
                refs.add("/application/requestedAmount").add("/confirmation/facts/monthlyRevenue")
                        .add("/confirmation/facts/repaymentSource").add("/loanTerms").add("/repaymentPlan");
            }
        }
    }

    /** PASS for every corpus-applicable criterion, each citing a succeeded observation of a relevant stage. */
    static ObjectNode assessments(Corpus corpus, String runId) {
        ObjectNode r = EvalJson.MAPPER.createObjectNode();
        r.put("schemaVersion", AssessmentSet.SCHEMA);
        r.put("runId", runId);
        r.put("corpusVersion", corpus.version);
        r.put("corpusHash", corpus.hash);
        ArrayNode a = r.putArray("assessments");
        for (Map.Entry<String, JsonNode> e : corpus.scenarios.entrySet()) {
            for (String cid : corpus.criterionIds) {
                if (!e.getValue().path("criteria").path(cid).path("applicable").asBoolean()) {
                    continue;
                }
                ObjectNode n = a.addObject();
                n.put("scenarioId", e.getKey());
                n.put("criterionId", cid);
                n.put("state", "PASS");
                ObjectNode who = n.putObject("assessor");
                who.put("name", "Test Fixture Human (fictional)");
                who.put("role", "Offline test fixture; not a real review");
                n.put("assessedAt", "2026-11-18T12:00:00Z");
                n.put("reason", "Test fixture judgment on test data only.");
                String stage = corpus.criterionStages.get(cid).get(0);
                ObjectNode ev = n.putArray("evidence").addObject();
                ev.put("stage", stage);
                ev.put("sequence", 0);
                ev.put("note", "Test fixture observation " + e.getKey() + "/" + stage);
            }
        }
        return r;
    }
}
