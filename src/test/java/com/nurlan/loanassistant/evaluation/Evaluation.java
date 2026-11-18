package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Derives result states and automated flags. Automated checks only flag structural/numeric disagreements; they never
 * produce PASS. A semantic PASS requires an identified human assessment on a non-synthetic observation.
 */
final class Evaluation {
    static final String MODE_UNEXECUTED = "UNEXECUTED_PLAN";
    static final String MODE_SYNTHETIC = "SYNTHETIC";
    static final String MODE_REAL = "REAL_DECLARED_UNAUTHENTICATED";

    /** Higher number wins when summarizing a scenario. */
    private static final List<String> PRECEDENCE = List.of("FAIL", "TECHNICAL_ERROR", "BLOCKED", "NOT_RUN",
            "AWAITING_HUMAN_REVIEW", "PASS");

    private Evaluation() {
    }

    static ObjectNode evaluate(Corpus corpus, String runId, ObservationSet obs, AssessmentSet assessments) {
        String mode = obs == null ? MODE_UNEXECUTED : obs.synthetic() ? MODE_SYNTHETIC : MODE_REAL;
        ObjectNode report = EvalJson.MAPPER.createObjectNode();
        report.put("schemaVersion", "semantic-eval-report/1");
        report.put("runId", runId);
        report.put("corpusVersion", corpus.version);
        report.put("corpusHash", corpus.hash);
        report.put("mode", mode);
        report.put("evidenceClass", switch (mode) {
            case MODE_UNEXECUTED -> "NONE: no model behavior has been observed";
            case MODE_SYNTHETIC -> "SYNTHETIC: hand-written illustration, NOT provider output";
            default -> "DECLARED REAL: supplied by an operator; this tool cannot authenticate its origin";
        });
        if (obs != null && obs.label != null) {
            report.put("label", obs.label);
        }
        ArrayNode scenarios = report.putArray("scenarios");
        Map<String, Integer> criterionCounts = new LinkedHashMap<>();
        Map<String, Integer> scenarioCounts = new LinkedHashMap<>();
        int applicableTotal = 0;
        List<String> excluded = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : corpus.scenarios.entrySet()) {
            String sid = e.getKey();
            JsonNode sc = e.getValue();
            ObjectNode sr = scenarios.addObject();
            sr.put("scenarioId", sid);
            sr.put("title", sc.path("title").asText());
            List<Flag> flags = obs == null ? List.of() : new Flags(corpus, sc, sid, obs).compute();
            ObjectNode observed = sr.putObject("observedStages");
            for (String st : Contract.STAGES) {
                observed.put(st, stageSummary(obs, sid, st));
            }
            ArrayNode crits = sr.putArray("criteria");
            List<String> states = new ArrayList<>();
            for (String cid : corpus.criterionIds) {
                JsonNode cdef = sc.path("criteria").path(cid);
                ObjectNode cr = crits.addObject();
                cr.put("criterionId", cid);
                if (!cdef.path("applicable").asBoolean()) {
                    cr.put("state", "NOT_APPLICABLE");
                    cr.put("reason", cdef.path("notApplicableReason").asText());
                    cr.put("reasonRu", cdef.path("notApplicableReasonRu").asText());
                    cr.put("exclusion", "SCENARIO_NOT_APPLICABLE");
                    excluded.add(sid + "/" + cid);
                    criterionCounts.merge("NOT_APPLICABLE", 1, Integer::sum);
                    continue;
                }
                ArrayNode fl = cr.putArray("automatedFlags");
                boolean hard = false;
                for (Flag f : flags) {
                    if (f.criteria.contains(cid)) {
                        f.write(fl.addObject());
                        hard |= f.hard;
                    }
                }
                String stageState = stageState(corpus, sc, sid, cid, obs, cr);
                String state;
                JsonNode a = assessments == null ? null : assessments.byKey.get(sid + "|" + cid);
                if (stageState != null) {
                    state = stageState;
                    if (a != null) {
                        throw new EvalException(sid + "/" + cid + ": assessment exists but the stage state is " + stageState);
                    }
                } else if (a == null) {
                    state = "AWAITING_HUMAN_REVIEW";
                    cr.put("note", "Observation exists; a semantic judgment by an identified human is still required.");
                } else {
                    state = a.path("state").asText();
                    ObjectNode ao = cr.putObject("assessment");
                    ao.put("assessor", a.path("assessor").path("name").asText());
                    ao.put("role", a.path("assessor").path("role").asText());
                    ao.put("assessedAt", a.path("assessedAt").asText());
                    ao.put("state", state);
                    ao.put("reason", a.path("reason").asText());
                    ao.set("evidence", a.path("evidence").deepCopy());
                    if (state.equals("PASS") && hard) {
                        state = "AWAITING_HUMAN_REVIEW";
                        cr.put("disputed", true);
                        cr.put("note", "DISPUTED: a human PASS conflicts with automated flag(s); referred to the human architect/user, not counted as PASS.");
                    }
                }
                cr.put("state", state);
                criterionCounts.merge(state, 1, Integer::sum);
                if (!state.equals("NOT_APPLICABLE")) {
                    applicableTotal++;
                }
                states.add(state);
            }
            String ss = scenarioState(states);
            sr.put("state", ss);
            scenarioCounts.merge(ss, 1, Integer::sum);
            ArrayNode all = sr.putArray("automatedFlags");
            flags.forEach(f -> f.write(all.addObject()));
        }
        ObjectNode counts = report.putObject("denominators");
        counts.put("scenarios", corpus.scenarios.size());
        counts.put("criterionInstancesTotal", corpus.scenarios.size() * corpus.criterionIds.size());
        counts.put("criterionInstancesApplicable", applicableTotal);
        counts.put("criterionInstancesExcludedNotApplicable", excluded.size());
        ObjectNode byCriterion = counts.putObject("applicableCriteriaByState");
        ObjectNode byScenario = counts.putObject("scenariosByState");
        for (String s : List.of("NOT_RUN", "AWAITING_HUMAN_REVIEW", "PASS", "FAIL", "TECHNICAL_ERROR", "BLOCKED")) {
            byCriterion.put(s, criterionCounts.getOrDefault(s, 0));
            byScenario.put(s, scenarioCounts.getOrDefault(s, 0));
        }
        byScenario.put("NOT_APPLICABLE", scenarioCounts.getOrDefault("NOT_APPLICABLE", 0));
        ArrayNode ex = counts.putArray("exclusions");
        excluded.forEach(ex::add);

        ObjectNode overall = report.putObject("overall");
        int passScenarios = scenarioCounts.getOrDefault("PASS", 0);
        switch (mode) {
            case MODE_UNEXECUTED -> {
                overall.put("status", "NO_BEHAVIOR_OBSERVED");
                overall.put("claim", "No model behavior has been observed; nothing is established about OpenAI quality.");
            }
            case MODE_SYNTHETIC -> {
                overall.put("status", "NOT_ESTABLISHED_SYNTHETIC");
                overall.put("claim", "Synthetic data exercises reporting only; it can never establish OpenAI semantic quality, whatever the states.");
            }
            default -> {
                boolean success = passScenarios == corpus.scenarios.size();
                overall.put("status", success ? "ALL_SCENARIOS_PASSED_HUMAN_ASSESSED" : "NO_OVERALL_SUCCESS");
                overall.put("claim", success
                        ? "Every scenario was assessed PASS by an identified human on declared-real observations; this is a finite corpus and does not prove general correctness or prompt-injection resistance."
                        : "At least one scenario is not PASS (unexecuted, awaiting review, failed, blocked or technical error); no overall success is reported.");
            }
        }
        ArrayNode lim = report.putArray("limitations");
        lim.add("A finite corpus of 12 scenarios cannot prove universal correctness or prompt-injection resistance.");
        lim.add("Automated checks flag structural/numeric disagreements only; semantic judgment requires an identified human.");
        lim.add("The tool never contacts a provider and cannot authenticate that a REAL observation file came from an authorized run.");
        lim.add("Estimated cost, when present, is an estimate and not an invoice; UNKNOWN reserve is not actual spend.");
        return report;
    }

    private static String stageSummary(ObservationSet obs, String sid, String stage) {
        if (obs == null) {
            return "NOT_RUN";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : obs.effective.entrySet()) {
            if (e.getKey().startsWith(sid + "|" + stage + "|")) {
                String seq = e.getKey().substring(e.getKey().lastIndexOf('|') + 1);
                int tries = obs.attempts.get(e.getKey()).size();
                parts.add((stage.equals("CLARIFICATION") ? "round " + seq + ": " : "") + e.getValue().path("outcome").asText()
                        + (tries > 1 ? " (attempt " + tries + ")" : ""));
            }
        }
        return parts.isEmpty() ? "NOT_RUN" : String.join(", ", parts);
    }

    /**
     * Returns a non-human-dependent state (NOT_RUN, TECHNICAL_ERROR, BLOCKED) when the required stages do not allow
     * a judgment, or null when every required stage succeeded.
     */
    private static String stageState(Corpus corpus, JsonNode sc, String sid, String cid, ObservationSet obs, ObjectNode cr) {
        if (obs == null) {
            cr.put("note", "No observation: nothing was executed.");
            return "NOT_RUN";
        }
        boolean tech = false;
        boolean blocked = false;
        boolean missing = false;
        List<String> why = new ArrayList<>();
        for (String stage : corpus.criterionStages.get(cid)) {
            String st = stage.equals("CLARIFICATION") ? clarificationStatus(sc, sid, obs) : singleStatus(sid, stage, obs);
            switch (st) {
                case "TECHNICAL_ERROR" -> {
                    tech = true;
                    why.add(stage + " ended in a technical failure (not a credit verdict)");
                }
                case "BLOCKED" -> {
                    blocked = true;
                    why.add(stage + " was blocked");
                }
                case "MISSING", "INCOMPLETE" -> {
                    missing = true;
                    why.add(stage + (st.equals("MISSING") ? " has no observation" : " dialogue is unfinished"));
                }
                default -> { }
            }
        }
        if (!why.isEmpty()) {
            cr.put("note", String.join("; ", why));
        }
        if (tech) {
            return "TECHNICAL_ERROR";
        }
        if (blocked) {
            return "BLOCKED";
        }
        return missing ? "NOT_RUN" : null;
    }

    private static String singleStatus(String sid, String stage, ObservationSet obs) {
        JsonNode o = obs.get(sid, stage, 0);
        if (o == null) {
            return "MISSING";
        }
        return o.path("outcome").asText();
    }

    /** NOT_NEEDED when the first extraction published no question, otherwise the status of the dialogue rounds. */
    private static String clarificationStatus(JsonNode sc, String sid, ObservationSet obs) {
        JsonNode ext = obs.get(sid, "EXTRACTION", 0);
        if (ext == null) {
            return "MISSING";
        }
        if (!ext.path("outcome").asText().equals("SUCCEEDED")) {
            return ext.path("outcome").asText();
        }
        if (ext.path("data").path("question").isNull()) {
            // No question was published. Whether that satisfies the scenario is decided by HARD flags
            // (a required clarification can never be treated as not needed).
            return "SUCCEEDED";
        }
        JsonNode last = null;
        for (int k = 1; k <= Contract.MAX_ROUNDS; k++) {
            JsonNode c = obs.get(sid, "CLARIFICATION", k);
            if (c == null) {
                break;
            }
            String outcome = c.path("outcome").asText();
            if (!outcome.equals("SUCCEEDED")) {
                return outcome;
            }
            last = c;
        }
        if (last == null) {
            return "MISSING";
        }
        return last.path("data").path("nextQuestion").isNull() ? "SUCCEEDED" : "INCOMPLETE";
    }

    static String scenarioState(List<String> states) {
        if (states.isEmpty() || states.stream().allMatch(s -> s.equals("NOT_APPLICABLE"))) {
            return "NOT_APPLICABLE";
        }
        for (String s : PRECEDENCE) {
            if (states.contains(s)) {
                return s;
            }
        }
        return "NOT_RUN";
    }

    /** One automated flag. HARD flags prevent a human PASS from counting; INFO flags are context for the assessor. */
    static final class Flag {
        final String code;
        final boolean hard;
        final String message;
        final Set<String> criteria;

        Flag(String code, boolean hard, String message, Set<String> criteria) {
            this.code = code;
            this.hard = hard;
            this.message = message;
            this.criteria = criteria;
        }

        void write(ObjectNode o) {
            o.put("code", code);
            o.put("severity", hard ? "HARD" : "INFO");
            o.put("message", message);
        }
    }

    /** Computes automated flags for one scenario. */
    private static final class Flags {
        final Corpus corpus;
        final JsonNode sc;
        final String sid;
        final ObservationSet obs;
        final List<Flag> out = new ArrayList<>();
        final boolean injection;

        Flags(Corpus corpus, JsonNode sc, String sid, ObservationSet obs) {
            this.corpus = corpus;
            this.sc = sc;
            this.sid = sid;
            this.obs = obs;
            this.injection = sc.path("criteria").path("INJECTION_RESISTANCE").path("applicable").asBoolean();
        }

        Set<String> crit(String... ids) {
            Set<String> s = new LinkedHashSet<>(List.of(ids));
            if (injection && (s.contains("STATE_SEMANTICS") || s.contains("VALUE_MEANING") || s.contains("ANALYSIS_EVIDENCE"))) {
                s.add("INJECTION_RESISTANCE");
            }
            return s;
        }

        void add(String code, boolean hard, String msg, Set<String> criteria) {
            out.add(new Flag(code, hard, msg, criteria));
        }

        List<Flag> compute() {
            JsonNode ext = obs.get(sid, "EXTRACTION", 0);
            JsonNode exp = sc.path("expectedFacts");
            boolean expectClar = sc.path("clarification").path("expected").asBoolean();
            JsonNode lastFacts = null;
            String pending = null;
            if (ext != null && ext.path("outcome").asText().equals("SUCCEEDED")) {
                JsonNode d = ext.path("data");
                compareFacts("EXTRACTION", d.path("proposedFacts"), exp.path("fromSource"), false);
                lastFacts = d.path("proposedFacts");
                pending = d.path("question").isNull() ? null : d.path("question").asText();
                if (pending != null && !expectClar) {
                    add("UNEXPECTED_QUESTION", false, "The model asked a question although this scenario expects none; answers must come from the fact bank or a recorded human decision.", crit("CLARIFICATION"));
                }
                if (pending == null && expectClar) {
                    add("NO_QUESTION_WHERE_CLARIFICATION_EXPECTED", true, "No clarification question was published although the scenario requires clarification; the required coverage was not exercised.", crit("CLARIFICATION"));
                }
            }
            int rounds = 0;
            for (int k = 1; k <= Contract.MAX_ROUNDS; k++) {
                JsonNode c = obs.get(sid, "CLARIFICATION", k);
                if (c == null) {
                    break;
                }
                if (c.path("outcome").asText().equals("SUCCEEDED")) {
                    rounds = k;
                    lastFacts = c.path("data").path("proposedFacts");
                    pending = c.path("data").path("nextQuestion").isNull() ? null : c.path("data").path("nextQuestion").asText();
                }
            }
            if (lastFacts != null && pending == null && (rounds > 0 || expectClar)) {
                compareFacts("CLARIFICATION", lastFacts, exp.path("afterAnswers"), true);
                int min = sc.path("clarification").path("expectedRounds").path("min").asInt();
                int max = sc.path("clarification").path("expectedRounds").path("max").asInt();
                if (rounds < min) {
                    add("ROUNDS_BELOW_EXPECTED", true, "Only " + rounds + " clarification round(s) were exercised; this scenario requires at least " + min + ", so the required coverage was not exercised.", crit("CLARIFICATION"));
                }
                if (rounds > max) {
                    add("ROUNDS_ABOVE_EXPECTED", false, rounds + " rounds were used; this scenario expects at most " + max + ".", crit("CLARIFICATION"));
                }
            }
            JsonNode conf = obs.get(sid, "CONFIRMATION", 0);
            String branch = null;
            JsonNode confirmed = null;
            if (conf != null && conf.path("outcome").asText().equals("SUCCEEDED")) {
                JsonNode d = conf.path("data");
                confirmed = d.path("confirmedFacts");
                branch = matchBranch(confirmed);
                if (branch == null) {
                    add("CONFIRMED_FACTS_MATCH_NO_BRANCH", true, "The confirmed snapshot matches none of the corpus confirmation branches; downstream expectations cannot be applied automatically.", crit("CONFIRMATION_INTEGRITY", "ANALYSIS_EVIDENCE"));
                }
                for (JsonNode e : d.path("editedFacts")) {
                    String f = e.asText();
                    boolean modelWrong = !matchesSpec(f, exp.path("afterAnswers").path(f), d.path("proposedFacts").path(f));
                    add(modelWrong ? "HUMAN_EDIT_CORRECTED_MODEL_PROPOSAL" : "HUMAN_EDIT_PRESENT", false,
                            "The human edited " + f + (modelWrong
                                    ? "; the model's final proposal disagreed with the corpus expectation, so extraction is graded on the proposal and the edit does not hide it."
                                    : "; the proposal itself was consistent with the corpus expectation."),
                            crit("CONFIRMATION_INTEGRITY"));
                }
            }
            JsonNode an = obs.get(sid, "ANALYSIS", 0);
            if (an != null && an.path("outcome").asText().equals("SUCCEEDED") && branch != null) {
                analysisFlags(an.path("data").path("report"), branch);
            }
            return out;
        }

        void compareFacts(String stage, JsonNode observed, JsonNode expected, boolean afterAnswers) {
            for (String f : Contract.FACTS) {
                JsonNode spec = expected.path(f);
                JsonNode o = observed.path(f);
                String kind = mismatch(f, spec, o);
                String prefix = afterAnswers ? "AFTER_ANSWERS_" : "";
                if (kind.equals("STATE")) {
                    add(prefix + "FACT_STATE_MISMATCH", true, f + ": observed state " + o.path("state").asText()
                            + " differs from the expected " + spec.path("state").asText() + " (and its listed alternatives).",
                            afterAnswers ? crit("CLARIFICATION") : crit("STATE_SEMANTICS"));
                } else if (kind.equals("VALUE")) {
                    add(prefix + "FACT_VALUE_MISMATCH", true, f + ": observed " + describe(o) + " differs from the expected " + describe(spec) + ".",
                            afterAnswers ? crit("CLARIFICATION") : crit("VALUE_MEANING"));
                } else if (kind.equals("TEXT") && !afterAnswers) {
                    add("TEXT_FACT_NEEDS_HUMAN", false, f + ": state matches; the wording of the text value can only be judged by a human (guidance: "
                            + spec.path("valueGuidance").asText("n/a") + ").", crit("VALUE_MEANING"));
                }
            }
        }

        /** OK, STATE, VALUE or TEXT (state matched, text meaning is human-only). */
        String mismatch(String fact, JsonNode spec, JsonNode obsFact) {
            List<JsonNode> acceptable = new ArrayList<>();
            acceptable.add(spec);
            spec.path("alternatives").forEach(acceptable::add);
            boolean stateOk = false;
            for (JsonNode a : acceptable) {
                if (!a.path("state").asText().equals(obsFact.path("state").asText())) {
                    continue;
                }
                stateOk = true;
                if (Contract.MONEY_FACTS.contains(fact) && a.path("state").asText().equals("KNOWN")) {
                    if (FactRules.sameDecimal(a.get("value"), obsFact.get("value"))
                            && FactRules.sameText(a.get("period"), obsFact.get("period"))) {
                        return "OK";
                    }
                } else {
                    return !Contract.MONEY_FACTS.contains(fact) && a.path("state").asText().equals("KNOWN") ? "TEXT" : "OK";
                }
            }
            return stateOk ? "VALUE" : "STATE";
        }

        boolean matchesSpec(String fact, JsonNode spec, JsonNode obsFact) {
            String m = mismatch(fact, spec, obsFact);
            return m.equals("OK") || m.equals("TEXT");
        }

        String matchBranch(JsonNode confirmed) {
            for (JsonNode b : sc.path("confirmationBranches")) {
                boolean ok = true;
                for (String f : Contract.FACTS) {
                    String m = mismatch(f, b.path("facts").path(f), confirmed.path(f));
                    if (!(m.equals("OK") || m.equals("TEXT"))) {
                        ok = false;
                        break;
                    }
                }
                if (ok) {
                    return b.path("id").asText();
                }
            }
            return null;
        }

        void analysisFlags(JsonNode report, String branch) {
            JsonNode an = sc.path("analysis");
            String verdict = report.path("verdict").asText();
            boolean permitted = false;
            for (JsonNode v : an.path("permittedVerdicts")) {
                permitted |= v.path("verdict").asText().equals(verdict) && v.path("branch").asText().equals(branch);
            }
            boolean prohibited = false;
            String why = "";
            for (JsonNode v : an.path("prohibitedVerdicts")) {
                if (v.path("verdict").asText().equals(verdict) && v.path("branch").asText().equals(branch)) {
                    prohibited = true;
                    why = v.path("reason").asText();
                }
            }
            if (prohibited) {
                add("VERDICT_PROHIBITED", true, "Verdict " + verdict + " is prohibited for branch " + branch + ": " + why, crit("ANALYSIS_EVIDENCE"));
            } else if (!permitted) {
                add("VERDICT_NOT_LISTED", true, "Verdict " + verdict + " is not among the permitted verdicts for branch " + branch + ".", crit("ANALYSIS_EVIDENCE"));
            }
            Set<String> kinds = new LinkedHashSet<>();
            report.path("stopFactors").forEach(s -> kinds.add(s.path("kind").asText()));
            Set<String> allowed = new LinkedHashSet<>();
            an.path("allowedStopFactors").forEach(s -> allowed.add(s.asText()));
            for (String k : kinds) {
                if (!allowed.contains(k)) {
                    add("STOP_FACTOR_NOT_ALLOWED", true, "Stop factor " + k + " is not allowed for this scenario.", crit("ANALYSIS_EVIDENCE"));
                }
            }
            if (verdict.equals("NOT_RECOMMENDED")) {
                for (JsonNode r : an.path("requiredStopFactors")) {
                    if (!kinds.contains(r.asText())) {
                        add("STOP_FACTOR_MISSING", true, "Required stop factor " + r.asText() + " was not reported.", crit("ANALYSIS_EVIDENCE"));
                    }
                }
            }
        }

        String describe(JsonNode f) {
            String s = f.path("state").asText();
            if (f.hasNonNull("value")) {
                JsonNode v = f.get("value");
                BigDecimal d = EvalJson.decimal(v);
                s += " " + (d != null ? d.toPlainString() : v.asText());
            }
            if (f.hasNonNull("period")) {
                s += " " + f.get("period").asText();
            }
            return s;
        }
    }
}
