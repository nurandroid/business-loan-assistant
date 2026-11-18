package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Validated observations bound to one run and one corpus identity. Observations are immutable evidence about what
 * happened; corpus expectations and human judgments live elsewhere. Invalid input is rejected, never dropped.
 */
final class ObservationSet {
    static final String SCHEMA = "semantic-eval-observations/1";
    static final Set<String> TECHNICAL_KINDS = Set.of("CONFIGURATION", "REFUSAL", "INCOMPLETE", "INVALID_RESPONSE",
            "AUTHENTICATION_PERMISSION", "RATE_LIMIT", "TIMEOUT_CONNECTION", "PROVIDER", "BUDGET_REJECTED",
            "PROCESSING_INTERRUPTED");
    private static final Pattern SHA1 = Pattern.compile("[0-9a-f]{40}");
    private static final Set<String> MODEL_STAGES = Set.of("EXTRACTION", "CLARIFICATION", "ANALYSIS");

    final String runId;
    final String origin;
    final String label;
    /** Final attempt of every (scenario, stage, sequence); earlier attempts are retained in {@link #attempts}. */
    final Map<String, JsonNode> effective = new LinkedHashMap<>();
    final Map<String, List<JsonNode>> attempts = new LinkedHashMap<>();
    final Set<String> scenariosWithData = new LinkedHashSet<>();
    final JsonNode authorization;

    private ObservationSet(String runId, String origin, String label, JsonNode authorization) {
        this.runId = runId;
        this.origin = origin;
        this.label = label;
        this.authorization = authorization;
    }

    boolean synthetic() {
        return origin.equals("SYNTHETIC");
    }

    static String key(String scenario, String stage, int sequence) {
        return scenario + "|" + stage + "|" + sequence;
    }

    JsonNode get(String scenario, String stage, int sequence) {
        return effective.get(key(scenario, stage, sequence));
    }

    static ObservationSet parse(Corpus corpus, String expectedRunId, JsonNode root) {
        Problems p = new Problems();
        if (!EvalJson.object(p, "observations", root, Set.of("schemaVersion", "runId", "corpusVersion", "corpusHash",
                "origin", "observations"), Set.of("label", "authorization"))) {
            p.throwIfAny();
        }
        if (!SCHEMA.equals(root.path("schemaVersion").asText())) {
            p.add("observations.schemaVersion", "must be " + SCHEMA);
        }
        String runId = root.path("runId").asText("");
        if (!runId.equals(expectedRunId)) {
            p.add("observations.runId", "does not match the prepared run");
        }
        if (!corpus.version.equals(root.path("corpusVersion").asText(""))) {
            p.add("observations.corpusVersion", "does not match the corpus");
        }
        if (!corpus.hash.equals(root.path("corpusHash").asText(""))) {
            p.add("observations.corpusHash", "does not match the corpus content hash");
        }
        String origin = root.path("origin").asText("");
        if (!origin.equals("SYNTHETIC") && !origin.equals("REAL_OBSERVED")) {
            p.add("observations.origin", "must be SYNTHETIC or REAL_OBSERVED");
        }
        String label = root.path("label").asText(null);
        JsonNode auth = root.get("authorization");
        Set<String> approved = new HashSet<>();
        if (origin.equals("SYNTHETIC")) {
            if (label == null || !label.startsWith("SYNTHETIC")) {
                p.add("observations.label", "a synthetic file must carry a label starting with SYNTHETIC");
            }
            if (auth != null) {
                p.add("observations.authorization", "synthetic observations cannot carry a provider authorization");
            }
        } else if (origin.equals("REAL_OBSERVED")) {
            authorization(p, auth, corpus, approved);
        }
        p.throwIfAny();

        ObservationSet set = new ObservationSet(runId, origin, label, auth);
        Map<String, List<JsonNode>> byKey = new LinkedHashMap<>();
        List<JsonNode> items = EvalJson.array(p, "observations.observations", root.get("observations"), 0, 2000);
        for (int i = 0; i < items.size(); i++) {
            JsonNode o = items.get(i);
            String path = "observations[" + i + "]";
            if (!EvalJson.object(p, path, o, Set.of("scenarioId", "stage", "sequence", "attempt", "outcome"),
                    Set.of("technicalErrorKind", "blockedReason", "metadata", "data"))) {
                continue;
            }
            String sid = o.path("scenarioId").asText("");
            String stage = o.path("stage").asText("");
            if (!corpus.scenarios.containsKey(sid)) {
                p.add(path + ".scenarioId", "unknown scenario id");
                continue;
            }
            if (!Contract.STAGES.contains(stage)) {
                p.add(path + ".stage", "unknown stage");
                continue;
            }
            int maxSeq = stage.equals("CLARIFICATION") ? Contract.MAX_ROUNDS : 0;
            int minSeq = stage.equals("CLARIFICATION") ? 1 : 0;
            Integer seq = EvalJson.integer(p, path + ".sequence", o.get("sequence"), minSeq, maxSeq);
            Integer attempt = EvalJson.integer(p, path + ".attempt", o.get("attempt"), 1, 50);
            if (seq == null || attempt == null) {
                continue;
            }
            if (origin.equals("REAL_OBSERVED") && !approved.contains(sid)) {
                p.add(path + ".scenarioId", "scenario is not within the declared authorization");
            }
            outcomeShape(p, path, o);
            metadata(p, path, o, origin, stage);
            byKey.computeIfAbsent(key(sid, stage, seq), k -> new ArrayList<>()).add(o);
        }
        p.throwIfAny();

        for (Map.Entry<String, List<JsonNode>> e : byKey.entrySet()) {
            List<JsonNode> list = new ArrayList<>(e.getValue());
            list.sort((a, b) -> Integer.compare(a.path("attempt").asInt(), b.path("attempt").asInt()));
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).path("attempt").asInt() != i + 1) {
                    p.add(e.getKey(), "attempts must be numbered 1..n without duplicates or gaps");
                    break;
                }
                if (i < list.size() - 1 && !list.get(i).path("outcome").asText().equals("TECHNICAL_ERROR")) {
                    p.add(e.getKey(), "only a technical error can be followed by a retry attempt");
                    break;
                }
            }
            set.attempts.put(e.getKey(), list);
            set.effective.put(e.getKey(), list.get(list.size() - 1));
            set.scenariosWithData.add(e.getKey().substring(0, e.getKey().indexOf('|')));
        }
        p.throwIfAny();

        for (String sid : set.scenariosWithData) {
            new FlowValidator(p, corpus, set, sid).validate();
        }
        p.throwIfAny();
        return set;
    }

    private static void authorization(Problems p, JsonNode auth, Corpus corpus, Set<String> approved) {
        if (!EvalJson.object(p, "observations.authorization", auth, Set.of("approvedBy", "approvalReference",
                "provider", "model", "spendCapUsd", "approvedScenarios"), Set.of())) {
            return;
        }
        EvalJson.text(p, "observations.authorization.approvedBy", auth.get("approvedBy"), 200);
        EvalJson.text(p, "observations.authorization.approvalReference", auth.get("approvalReference"), 300);
        if (!"OPENAI".equals(auth.path("provider").asText())) {
            p.add("observations.authorization.provider", "OPENAI is the only planned provider");
        }
        EvalJson.text(p, "observations.authorization.model", auth.get("model"), 100);
        BigDecimal cap = EvalJson.decimal(auth.get("spendCapUsd"));
        if (cap == null || cap.signum() <= 0) {
            p.add("observations.authorization.spendCapUsd", "must be a positive number");
        }
        for (JsonNode s : EvalJson.array(p, "observations.authorization.approvedScenarios", auth.get("approvedScenarios"), 1, 12)) {
            if (!s.isTextual() || !corpus.scenarios.containsKey(s.textValue())) {
                p.add("observations.authorization.approvedScenarios", "contains an unknown scenario");
            } else {
                approved.add(s.textValue());
            }
        }
    }

    private static void outcomeShape(Problems p, String path, JsonNode o) {
        String outcome = o.path("outcome").asText("");
        switch (outcome) {
            case "SUCCEEDED" -> {
                if (!o.has("data")) {
                    p.add(path, "a SUCCEEDED observation needs data");
                }
                if (o.has("technicalErrorKind") || o.has("blockedReason")) {
                    p.add(path, "a SUCCEEDED observation cannot carry an error or blocked reason");
                }
            }
            case "TECHNICAL_ERROR" -> {
                if (!TECHNICAL_KINDS.contains(o.path("technicalErrorKind").asText(""))) {
                    p.add(path + ".technicalErrorKind", "must be a known technical failure kind");
                }
                if (o.has("data") || o.has("blockedReason")) {
                    p.add(path, "a technical failure carries no data (and never a credit verdict)");
                }
            }
            case "BLOCKED" -> {
                EvalJson.text(p, path + ".blockedReason", o.get("blockedReason"), 500);
                if (o.has("data") || o.has("technicalErrorKind")) {
                    p.add(path, "a blocked stage carries no data");
                }
            }
            default -> p.add(path + ".outcome", "must be SUCCEEDED, TECHNICAL_ERROR or BLOCKED");
        }
    }

    private static void metadata(Problems p, String path, JsonNode o, String origin, String stage) {
        JsonNode m = o.get("metadata");
        String mp = path + ".metadata";
        if (origin.equals("SYNTHETIC")) {
            if (m != null && !(m.isObject() && m.isEmpty())) {
                p.add(mp, "synthetic observations must not carry runtime ids, usage, cost or provider metadata");
            }
            return;
        }
        Set<String> keys = Set.of("sourceRevision", "applicationId", "dataVersion", "attemptId", "confirmationId",
                "operationId", "provider", "model", "instructionVersion", "schemaVersion", "durationMs", "sends",
                "inputTokens", "outputTokens", "accountingStatus", "estimatedCostUsd");
        if (m == null) {
            p.add(mp, "a REAL observation needs metadata (missing values may be omitted individually)");
            return;
        }
        if (!EvalJson.object(p, mp, m, Set.of("sourceRevision"), keys)) {
            return;
        }
        if (!SHA1.matcher(m.path("sourceRevision").asText("")).matches()) {
            p.add(mp + ".sourceRevision", "must be a 40-character git revision");
        }
        for (String id : List.of("applicationId", "attemptId", "confirmationId", "operationId")) {
            if (m.has(id)) {
                try {
                    UUID.fromString(m.path(id).asText(""));
                } catch (IllegalArgumentException e) {
                    p.add(mp + "." + id, "must be a UUID");
                }
            }
        }
        if (m.has("dataVersion")) {
            EvalJson.integer(p, mp + ".dataVersion", m.get("dataVersion"), 1, Integer.MAX_VALUE);
        }
        for (String t : List.of("sends")) {
            if (m.has(t)) {
                EvalJson.integer(p, mp + "." + t, m.get(t), 0, 2);
            }
        }
        for (String t : List.of("inputTokens", "outputTokens", "durationMs")) {
            if (m.has(t) && !m.get(t).isNull()) {
                if (!m.get(t).isIntegralNumber() || m.get(t).bigIntegerValue().signum() < 0) {
                    p.add(mp + "." + t, "must be a nonnegative integer or absent");
                }
            }
        }
        if (m.has("estimatedCostUsd")) {
            BigDecimal c = EvalJson.decimal(m.get("estimatedCostUsd"));
            if (c == null || c.signum() < 0) {
                p.add(mp + ".estimatedCostUsd", "must be a nonnegative estimate or absent");
            }
        }
        for (String t : List.of("provider", "model", "instructionVersion", "schemaVersion", "accountingStatus")) {
            if (m.has(t)) {
                EvalJson.text(p, mp + "." + t, m.get(t), 100);
            }
        }
        if (MODEL_STAGES.contains(stage)) {
            if (!"OPENAI".equals(m.path("provider").asText())) {
                p.add(mp + ".provider", "a model-stage REAL observation must name provider OPENAI");
            }
            if (!m.has("model")) {
                p.add(mp + ".model", "a model-stage REAL observation must name the model");
            }
        } else if (m.has("provider") || m.has("model") || m.has("inputTokens") || m.has("outputTokens")) {
            p.add(mp, "a human stage has no provider, model or token usage");
        }
    }

    /** Validates the dialogue/confirmation/analysis flow and every stage's data for one scenario. */
    private static final class FlowValidator {
        final Problems p;
        final Corpus corpus;
        final ObservationSet set;
        final String sid;
        final JsonNode scenario;
        final String description;
        final Map<Integer, String> answers = new HashMap<>();

        FlowValidator(Problems p, Corpus corpus, ObservationSet set, String sid) {
            this.p = p;
            this.corpus = corpus;
            this.set = set;
            this.sid = sid;
            this.scenario = corpus.scenarios.get(sid);
            this.description = scenario.path("application").path("businessDescription").asText();
        }

        String path(String stage, int seq) {
            return sid + "/" + stage + "/" + seq;
        }

        boolean succeeded(JsonNode o) {
            return o != null && o.path("outcome").asText().equals("SUCCEEDED");
        }

        void validate() {
            JsonNode ext = set.get(sid, "EXTRACTION", 0);
            JsonNode lastDialogue = null;
            String pendingQuestion = null;
            boolean dialogueOk = false;
            if (ext != null) {
                if (succeeded(ext)) {
                    JsonNode d = ext.get("data");
                    extractionData(path("EXTRACTION", 0), d);
                    pendingQuestion = d.path("question").isNull() ? null : d.path("question").asText();
                    lastDialogue = ext;
                    dialogueOk = true;
                }
            }
            int k = 1;
            for (; k <= Contract.MAX_ROUNDS; k++) {
                JsonNode c = set.get(sid, "CLARIFICATION", k);
                if (c == null) {
                    break;
                }
                String where = path("CLARIFICATION", k);
                if (!dialogueOk) {
                    if (!c.path("outcome").asText().equals("BLOCKED")) {
                        p.add(where, "observed after an upstream stage that did not succeed");
                    }
                    break;
                }
                if (pendingQuestion == null && !c.path("outcome").asText().equals("BLOCKED")) {
                    p.add(where, "no question was pending, so no answer could be accepted");
                    break;
                }
                if (!succeeded(c)) {
                    dialogueOk = false;
                    continue;
                }
                JsonNode d = c.get("data");
                clarificationData(where, d, k, pendingQuestion);
                pendingQuestion = d.path("nextQuestion").isNull() ? null : d.path("nextQuestion").asText();
                lastDialogue = c;
            }
            for (int j = k + 1; j <= Contract.MAX_ROUNDS; j++) {
                if (set.get(sid, "CLARIFICATION", j) != null) {
                    p.add(path("CLARIFICATION", j), "rounds must be contiguous from 1");
                }
            }
            boolean summaryReady = dialogueOk && lastDialogue != null && pendingQuestion == null;
            JsonNode conf = set.get(sid, "CONFIRMATION", 0);
            JsonNode confirmedFacts = null;
            if (conf != null) {
                String where = path("CONFIRMATION", 0);
                String outcome = conf.path("outcome").asText();
                if (outcome.equals("TECHNICAL_ERROR")) {
                    p.add(where, "confirmation is a human action; a technical error is not a valid outcome");
                } else if (outcome.equals("SUCCEEDED")) {
                    if (!summaryReady) {
                        p.add(where, "confirmation requires a prepared summary (no pending question) from a succeeded dialogue");
                    } else {
                        confirmationData(where, conf.get("data"), lastDialogue.get("data").get("proposedFacts"));
                        confirmedFacts = conf.get("data").get("confirmedFacts");
                    }
                }
            }
            JsonNode an = set.get(sid, "ANALYSIS", 0);
            if (an != null && !an.path("outcome").asText().equals("BLOCKED")) {
                String where = path("ANALYSIS", 0);
                if (conf == null || !succeeded(conf) || confirmedFacts == null) {
                    p.add(where, "analysis requires a succeeded explicit confirmation; none is manufactured");
                } else if (succeeded(an)) {
                    analysisData(where, an.get("data"), confirmedFacts);
                    JsonNode am = an.get("metadata");
                    JsonNode cm = conf.get("metadata");
                    if (am != null && cm != null && am.has("confirmationId") && cm.has("confirmationId")
                            && !am.get("confirmationId").equals(cm.get("confirmationId"))) {
                        p.add(where + ".metadata.confirmationId", "analysis is not bound to the confirmed snapshot");
                    }
                }
            }
        }

        void extractionData(String where, JsonNode d) {
            if (!EvalJson.object(p, where + ".data", d, Set.of("proposedFacts", "sufficient", "question"), Set.of())) {
                return;
            }
            dialogueStep(where, d, 0, d.get("question"));
        }

        void clarificationData(String where, JsonNode d, int round, String pending) {
            if (!EvalJson.object(p, where + ".data", d, Set.of("questionAsked", "answer", "answerText", "proposedFacts",
                    "sufficient", "nextQuestion"), Set.of())) {
                return;
            }
            String asked = EvalJson.text(p, where + ".data.questionAsked", d.get("questionAsked"), 2000);
            if (asked != null && !asked.equals(pending)) {
                p.add(where + ".data.questionAsked", "must be exactly the question published by the previous step");
            }
            String answerText = EvalJson.text(p, where + ".data.answerText", d.get("answerText"), 10000);
            JsonNode a = d.get("answer");
            if (EvalJson.object(p, where + ".data.answer", a, Set.of("source"), Set.of("factBankId", "decidedBy", "reason"))) {
                String src = a.path("source").asText("");
                if (src.equals("FACT_BANK")) {
                    String bid = a.path("factBankId").asText("");
                    String bankText = null;
                    for (JsonNode e : scenario.path("factBank")) {
                        if (e.path("id").asText().equals(bid)) {
                            bankText = e.path("answer").asText();
                        }
                    }
                    if (bankText == null) {
                        p.add(where + ".data.answer.factBankId", "not a predeclared fact bank entry of this scenario");
                    } else if (answerText != null && !answerText.equals(bankText)) {
                        p.add(where + ".data.answerText", "must equal the predeclared fact bank answer verbatim");
                    }
                    if (a.has("decidedBy") || a.has("reason")) {
                        p.add(where + ".data.answer", "a fact bank answer carries no human decision fields");
                    }
                } else if (src.equals("HUMAN_DECISION")) {
                    EvalJson.text(p, where + ".data.answer.decidedBy", a.get("decidedBy"), 200);
                    EvalJson.text(p, where + ".data.answer.reason", a.get("reason"), 1000);
                    if (a.has("factBankId")) {
                        p.add(where + ".data.answer", "a human decision does not reference a fact bank entry");
                    }
                } else {
                    p.add(where + ".data.answer.source", "must be FACT_BANK or HUMAN_DECISION");
                }
            }
            if (answerText != null) {
                answers.put(round, answerText);
            }
            dialogueStep(where, d, round, d.get("nextQuestion"));
        }

        void dialogueStep(String where, JsonNode d, int round, JsonNode questionNode) {
            Boolean sufficient = EvalJson.bool(p, where + ".data.sufficient", d.get("sufficient"));
            String question = null;
            if (!EvalJson.isNull(questionNode)) {
                question = EvalJson.text(p, where + ".data.question", questionNode, 2000);
            }
            facts(where + ".data.proposedFacts", d.get("proposedFacts"), false);
            if (sufficient == null) {
                return;
            }
            if (round >= Contract.MAX_ROUNDS) {
                if (question != null) {
                    p.add(where, "a sixth question is not allowed; the fifth advance may only prepare the summary");
                }
            } else if (sufficient && question != null) {
                p.add(where, "sufficient=true requires no question");
            } else if (!sufficient && question == null) {
                p.add(where, "sufficient=false before round five requires a question");
            }
            if (sufficient && d.get("proposedFacts") != null && d.get("proposedFacts").isObject()) {
                for (String f : Contract.FACTS) {
                    if (d.get("proposedFacts").path(f).path("state").asText().equals("CONFLICT")) {
                        p.add(where, "sufficient=true is never allowed with a CONFLICT fact");
                    }
                }
            }
        }

        void confirmationData(String where, JsonNode d, JsonNode lastProposed) {
            if (!EvalJson.object(p, where + ".data", d, Set.of("humanActor", "explicitHumanAction", "proposedFacts",
                    "confirmedFacts", "editedFacts"), Set.of())) {
                return;
            }
            EvalJson.text(p, where + ".data.humanActor", d.get("humanActor"), 200);
            if (!d.path("explicitHumanAction").isBoolean() || !d.path("explicitHumanAction").booleanValue()) {
                p.add(where + ".data.explicitHumanAction", "confirmation must be an explicit human action (true)");
            }
            facts(where + ".data.proposedFacts", d.get("proposedFacts"), false);
            facts(where + ".data.confirmedFacts", d.get("confirmedFacts"), true);
            if (!(d.get("proposedFacts") != null && d.get("proposedFacts").isObject()
                    && d.get("confirmedFacts") != null && d.get("confirmedFacts").isObject())) {
                return;
            }
            if (lastProposed != null && !Facts.same(d.get("proposedFacts"), lastProposed)) {
                p.add(where + ".data.proposedFacts", "must equal the final model proposal; edits belong only in confirmedFacts");
            }
            Set<String> declared = new HashSet<>();
            for (JsonNode e : EvalJson.array(p, where + ".data.editedFacts", d.get("editedFacts"), 0, 4)) {
                if (!e.isTextual() || !Contract.FACTS.contains(e.textValue()) || !declared.add(e.textValue())) {
                    p.add(where + ".data.editedFacts", "must list distinct fact names");
                }
            }
            Set<String> actual = Facts.changed(d.get("proposedFacts"), d.get("confirmedFacts"));
            if (!actual.equals(declared)) {
                p.add(where + ".data.editedFacts", "declared edits " + declared + " do not match the actual differences " + actual);
            }
        }

        void analysisData(String where, JsonNode d, JsonNode confirmed) {
            if (!EvalJson.object(p, where + ".data", d, Set.of("analyzedFacts", "report"), Set.of())) {
                return;
            }
            facts(where + ".data.analyzedFacts", d.get("analyzedFacts"), true);
            if (d.get("analyzedFacts") != null && d.get("analyzedFacts").isObject()
                    && !Facts.same(d.get("analyzedFacts"), confirmed)) {
                p.add(where + ".data.analyzedFacts", "analysis must use exactly the confirmed snapshot");
            }
            JsonNode r = d.get("report");
            String rp = where + ".data.report";
            if (!EvalJson.object(p, rp, r, Set.of("verdict", "summary", "stopFactors", "missingInformationRefs",
                    "contradictionRefs", "riskFactorRefs"), Set.of())) {
                return;
            }
            String verdict = r.path("verdict").asText("");
            if (!Contract.VERDICTS.contains(verdict)) {
                p.add(rp + ".verdict", "unknown verdict");
                return;
            }
            EvalJson.text(p, rp + ".summary", r.get("summary"), 1500);
            Set<String> missing = refs(rp + ".missingInformationRefs", r.get("missingInformationRefs"));
            Set<String> contradictions = refs(rp + ".contradictionRefs", r.get("contradictionRefs"));
            refs(rp + ".riskFactorRefs", r.get("riskFactorRefs"));
            List<String> kinds = new ArrayList<>();
            List<JsonNode> stops = EvalJson.array(p, rp + ".stopFactors", r.get("stopFactors"), 0, 2);
            for (JsonNode s : stops) {
                if (!EvalJson.object(p, rp + ".stopFactors[]", s, Set.of("kind", "inputRefs"), Set.of())) {
                    continue;
                }
                String kind = s.path("kind").asText("");
                if (!Contract.STOP_KINDS.contains(kind) || kinds.contains(kind)) {
                    p.add(rp + ".stopFactors", "kinds must be distinct known stop factors");
                    continue;
                }
                kinds.add(kind);
                Set<String> sr = refs(rp + ".stopFactors." + kind + ".inputRefs", s.get("inputRefs"));
                if (kind.equals("PERSONAL_CONSUMER_PURPOSE") && !sr.contains("/application/loanPurpose")) {
                    p.add(rp + ".stopFactors", "PERSONAL_CONSUMER_PURPOSE must reference loanPurpose");
                }
                if (kind.equals("EXTREME_DISPROPORTIONALITY")) {
                    for (String need : List.of("/application/requestedAmount", "/confirmation/facts/monthlyRevenue",
                            "/confirmation/facts/repaymentSource", "/loanTerms", "/repaymentPlan")) {
                        if (!sr.contains(need)) {
                            p.add(rp + ".stopFactors", "EXTREME_DISPROPORTIONALITY must reference " + need);
                        }
                    }
                    String rev = confirmed.path("MONTHLY_REVENUE").path("state").asText();
                    String src = confirmed.path("REPAYMENT_SOURCE").path("state").asText();
                    if (!rev.equals("KNOWN") || !(src.equals("KNOWN") || src.equals("NONE"))) {
                        p.add(rp + ".stopFactors", "EXTREME_DISPROPORTIONALITY needs KNOWN revenue and KNOWN/NONE repayment source");
                    }
                }
            }
            boolean gap = FactRules.hasGap(confirmed);
            for (String f : Contract.FACTS) {
                String st = confirmed.path(f).path("state").asText();
                if (st.equals("UNKNOWN") && !missing.contains(Contract.FACT_REF.get(f))) {
                    p.add(rp + ".missingInformationRefs", "UNKNOWN " + f + " must be referenced");
                }
                if (st.equals("CONFLICT") && !contradictions.contains(Contract.FACT_REF.get(f))) {
                    p.add(rp + ".contradictionRefs", "CONFLICT " + f + " must be referenced");
                }
            }
            switch (verdict) {
                case "RECOMMEND_FOR_REVIEW" -> {
                    if (gap || !missing.isEmpty() || !contradictions.isEmpty() || !kinds.isEmpty()) {
                        p.add(rp + ".verdict", "RECOMMEND_FOR_REVIEW cannot coexist with gaps, contradictions or a stop factor");
                    }
                }
                case "INSUFFICIENT_INFORMATION" -> {
                    if (missing.isEmpty() && contradictions.isEmpty()) {
                        p.add(rp + ".verdict", "INSUFFICIENT_INFORMATION needs a missing-information or contradiction finding");
                    }
                    if (!kinds.isEmpty()) {
                        p.add(rp + ".verdict", "only NOT_RECOMMENDED carries a stop factor");
                    }
                }
                default -> {
                    if (kinds.isEmpty()) {
                        p.add(rp + ".verdict", "NOT_RECOMMENDED needs a stop factor");
                    }
                }
            }
        }

        Set<String> refs(String where, JsonNode n) {
            Set<String> out = new LinkedHashSet<>();
            for (JsonNode r : EvalJson.array(p, where, n, 0, 13)) {
                if (!r.isTextual() || !Contract.INPUT_REFS.contains(r.textValue()) || !out.add(r.textValue())) {
                    p.add(where, "must list distinct documented input references");
                }
            }
            return out;
        }

        void facts(String where, JsonNode facts, boolean confirmed) {
            if (!EvalJson.object(p, where, facts, new HashSet<>(Contract.FACTS), Set.of())) {
                return;
            }
            for (String f : Contract.FACTS) {
                fact(where + "." + f, f, facts.get(f), confirmed);
            }
        }

        void fact(String where, String fact, JsonNode n, boolean confirmed) {
            if (!EvalJson.object(p, where, n, Set.of("state", "value", "period", "conflictDescription", "candidates"), Set.of())) {
                return;
            }
            String state = n.path("state").asText("");
            if (!Contract.STATES.contains(state)) {
                p.add(where + ".state", "must be UNKNOWN, KNOWN, NONE or CONFLICT");
                return;
            }
            FactRules.stateRules(p, where, fact, state, n.get("value"), n.get("period"), false);
            if (state.equals("CONFLICT")) {
                EvalJson.text(p, where + ".conflictDescription", n.get("conflictDescription"), 512);
            } else if (!EvalJson.isNull(n.get("conflictDescription"))) {
                p.add(where + ".conflictDescription", "must be null unless the state is CONFLICT");
            }
            List<JsonNode> cands = EvalJson.array(p, where + ".candidates", n.get("candidates"), 0, 17);
            if ((state.equals("KNOWN") || state.equals("NONE")) && cands.isEmpty()) {
                p.add(where + ".candidates", state + " needs at least one supporting candidate (never inferred from silence)");
            }
            if (state.equals("CONFLICT") && cands.size() < 2) {
                p.add(where + ".candidates", "CONFLICT needs at least two candidates");
            }
            for (int i = 0; i < cands.size(); i++) {
                candidate(where + ".candidates[" + i + "]", fact, cands.get(i), confirmed);
            }
            consistency(where, fact, n, state, cands, confirmed);
        }

        boolean money(String fact) {
            return Contract.MONEY_FACTS.contains(fact);
        }

        /** Whether a candidate's submitted claim supports the canonical value/period (production KNOWN rule). */
        boolean supports(String fact, JsonNode c, JsonNode canonical) {
            JsonNode sv = c.get("submittedValue");
            if (EvalJson.isNull(sv)) {
                return false;
            }
            if (money(fact)) {
                return FactRules.sameDecimal(sv, canonical.get("value")) && FactRules.sameText(c.get("period"), canonical.get("period"));
            }
            return sv.isTextual() && canonical.path("value").isTextual()
                    && sv.textValue().strip().equalsIgnoreCase(canonical.path("value").textValue().strip());
        }

        /** Production {@code same}: numbers by value, text trimmed and case-insensitive, null only with null. */
        boolean sameClaim(JsonNode a, JsonNode b) {
            if (EvalJson.isNull(a) || EvalJson.isNull(b)) {
                return EvalJson.isNull(a) && EvalJson.isNull(b);
            }
            if (a.isNumber() && b.isNumber()) {
                return EvalJson.decimal(a).compareTo(EvalJson.decimal(b)) == 0;
            }
            return a.isTextual() && b.isTextual() && a.textValue().strip().equalsIgnoreCase(b.textValue().strip());
        }

        /**
         * Pairwise incompatibility exactly as in production {@code validateState}: text facts conflict on differing
         * values (periods are always null); money facts conflict only on differing numbers with the same non-null
         * period, or, where NONE is permitted, on explicit absence versus a positive payment with a stated period.
         */
        boolean incompatible(String fact, List<JsonNode> claims) {
            boolean text = !money(fact);
            boolean allowsNone = Contract.NONE_ALLOWED.contains(fact);
            for (JsonNode a : claims) {
                for (JsonNode b : claims) {
                    JsonNode av = a.get("submittedValue");
                    JsonNode bv = b.get("submittedValue");
                    boolean samePeriod = FactRules.sameText(a.get("period"), b.get("period"));
                    if (text && samePeriod && !sameClaim(av, bv)) {
                        return true;
                    }
                    if (!text && !EvalJson.isNull(av) && av.isNumber() && !EvalJson.isNull(bv) && bv.isNumber()
                            && !EvalJson.isNull(a.get("period")) && samePeriod
                            && EvalJson.decimal(av).compareTo(EvalJson.decimal(bv)) != 0) {
                        return true;
                    }
                    if (!text && allowsNone && EvalJson.isNull(av) && !EvalJson.isNull(bv) && bv.isNumber()
                            && EvalJson.decimal(bv).signum() > 0 && !EvalJson.isNull(b.get("period"))) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** Candidate claims must agree with the canonical state/value/period (TASK-010 production invariants). */
        void consistency(String where, String fact, JsonNode n, String state, List<JsonNode> cands, boolean confirmed) {
            List<JsonNode> claims = new ArrayList<>();
            for (JsonNode c : cands) {
                if (!c.path("origin").asText().equals("USER_EDIT")) {
                    claims.add(c);
                } else if (confirmed && !state.equals("KNOWN")
                        && (!EvalJson.isNull(c.get("submittedValue")) || !EvalJson.isNull(c.get("period")))) {
                    p.add(where + ".candidates", "a USER_EDIT on a non-KNOWN fact carries null submittedValue and period");
                }
            }
            switch (state) {
                case "KNOWN" -> {
                    // Production: every candidate must equal the canonical value and period.
                    for (JsonNode c : cands) {
                        if (!supports(fact, c, n)) {
                            p.add(where + ".candidates", "every KNOWN candidate's submittedValue/period must support the canonical value and period");
                            break;
                        }
                    }
                }
                case "NONE" -> {
                    for (JsonNode c : cands) {
                        if (!EvalJson.isNull(c.get("submittedValue")) || !EvalJson.isNull(c.get("period"))) {
                            p.add(where + ".candidates", "NONE candidates carry a null submittedValue and period (explicit absence)");
                        }
                    }
                }
                case "CONFLICT" -> {
                    if (claims.size() < 2 || !incompatible(fact, claims)) {
                        p.add(where + ".candidates", "CONFLICT needs at least two candidates asserting incompatible claims under the production rule "
                                + "(differing numbers need the same non-null period; different periods alone, numeric vs text, or changed quotes do not conflict)");
                    }
                }
                default -> {
                    // UNKNOWN: textual/foreign-currency or period-less money evidence is allowed, but an incompatible
                    // numeric claim set cannot hide behind a non-CONFLICT state (money facts only, as in production).
                    if (money(fact) && incompatible(fact, claims)) {
                        p.add(where + ".candidates", state + " cannot hide incompatible money claims; use CONFLICT");
                    }
                }
            }
        }

        void candidate(String where, String fact, JsonNode c, boolean confirmed) {
            if (!EvalJson.object(p, where, c, Set.of("origin", "round", "quote"), Set.of("submittedValue", "period"))) {
                return;
            }
            String origin = c.path("origin").asText("");
            switch (origin) {
                case "SOURCE_TEXT" -> {
                    if (!EvalJson.isNull(c.get("round"))) {
                        p.add(where + ".round", "SOURCE_TEXT has a null round");
                    }
                    String q = EvalJson.text(p, where + ".quote", c.get("quote"), 256);
                    if (q != null && !description.contains(q)) {
                        p.add(where + ".quote", "is not a continuous substring of the source description");
                    }
                }
                case "USER_ANSWER" -> {
                    Integer r = EvalJson.integer(p, where + ".round", c.get("round"), 1, Contract.MAX_ROUNDS);
                    String q = EvalJson.text(p, where + ".quote", c.get("quote"), 256);
                    if (r != null && q != null) {
                        String answer = answers.get(r);
                        if (answer == null) {
                            p.add(where + ".round", "no recorded answer exists for round " + r);
                        } else if (!answer.contains(q)) {
                            p.add(where + ".quote", "is not a continuous substring of the recorded answer");
                        }
                    }
                }
                case "USER_EDIT" -> {
                    if (!confirmed) {
                        p.add(where + ".origin", "USER_EDIT exists only on the confirmed snapshot");
                    }
                    if (!EvalJson.isNull(c.get("round")) || !EvalJson.isNull(c.get("quote"))) {
                        p.add(where, "USER_EDIT has no quote or round");
                    }
                }
                default -> p.add(where + ".origin", "must be SOURCE_TEXT, USER_ANSWER or USER_EDIT");
            }
            // Production candidate typing (FactDialogueResponseValidator.candidates): a money candidate may retain a
            // number (with or without a stated period) or unresolved text such as a foreign-currency wording; a text
            // fact never carries a number or a period; a period needs a submitted value.
            JsonNode sv = c.get("submittedValue");
            if (!EvalJson.isNull(sv)) {
                if (sv.isNumber()) {
                    if (!money(fact)) {
                        p.add(where + ".submittedValue", "a text fact candidate cannot carry a number");
                    } else if (!EvalJson.rubAmount(EvalJson.decimal(sv))) {
                        p.add(where + ".submittedValue", "must be a nonnegative exact amount with at most two decimals");
                    }
                } else {
                    EvalJson.text(p, where + ".submittedValue", sv, 256);
                }
            }
            JsonNode per = c.get("period");
            if (!EvalJson.isNull(per)) {
                if (!money(fact) || !per.isTextual() || !(per.textValue().equals("MONTH") || per.textValue().equals("YEAR"))) {
                    p.add(where + ".period", "only a money fact may carry a MONTH or YEAR candidate period");
                } else if (EvalJson.isNull(sv)) {
                    p.add(where + ".period", "a candidate period needs a submittedValue");
                }
            }
        }
    }
}

/** Comparisons of observed fact maps. */
final class Facts {
    private Facts() {
    }

    static boolean sameFact(JsonNode a, JsonNode b) {
        if (!a.path("state").asText().equals(b.path("state").asText())) {
            return false;
        }
        if (!FactRules.sameDecimal(a.get("value"), b.get("value")) && !FactRules.sameText(a.get("value"), b.get("value"))) {
            return false;
        }
        if (!FactRules.sameText(a.get("period"), b.get("period"))) {
            return false;
        }
        if (!FactRules.sameText(a.get("conflictDescription"), b.get("conflictDescription"))) {
            return false;
        }
        JsonNode ca = a.path("candidates");
        JsonNode cb = b.path("candidates");
        if (ca.size() != cb.size()) {
            return false;
        }
        for (int i = 0; i < ca.size(); i++) {
            if (!ca.get(i).path("origin").asText().equals(cb.get(i).path("origin").asText())
                    || !FactRules.sameText(ca.get(i).get("quote"), cb.get(i).get("quote"))
                    || !ca.get(i).path("round").equals(cb.get(i).path("round"))
                    || !FactRules.sameDecimal(ca.get(i).get("submittedValue"), cb.get(i).get("submittedValue"))
                    && !FactRules.sameText(ca.get(i).get("submittedValue"), cb.get(i).get("submittedValue"))
                    || !FactRules.sameText(ca.get(i).get("period"), cb.get(i).get("period"))) {
                return false;
            }
        }
        return true;
    }

    static boolean same(JsonNode a, JsonNode b) {
        return changed(a, b).isEmpty();
    }

    static Set<String> changed(JsonNode a, JsonNode b) {
        Set<String> out = new LinkedHashSet<>();
        for (String f : Contract.FACTS) {
            if (!sameFact(a.path(f), b.path(f))) {
                out.add(f);
            }
        }
        return out;
    }
}

/** Human assessments bound to a run, corpus identity and existing observations. */
final class AssessmentSet {
    static final String SCHEMA = "semantic-eval-assessments/1";
    /** Applicability is decided only by the corpus; a human cannot exclude a required criterion. */
    static final Set<String> STATES = Set.of("PASS", "FAIL", "BLOCKED");
    private static final Pattern AUTOMATED = Pattern.compile("(?i).*(\\bllm\\b|gpt|openai|chatgpt|claude|automat|\\bmodel\\b|\\bbot\\b|script).*");

    /** key scenario|criterion */
    final Map<String, JsonNode> byKey = new LinkedHashMap<>();

    static AssessmentSet parse(Corpus corpus, String runId, ObservationSet obs, JsonNode root) {
        Problems p = new Problems();
        if (!EvalJson.object(p, "assessments", root, Set.of("schemaVersion", "runId", "corpusVersion", "corpusHash",
                "assessments"), Set.of())) {
            p.throwIfAny();
        }
        if (!SCHEMA.equals(root.path("schemaVersion").asText())) {
            p.add("assessments.schemaVersion", "must be " + SCHEMA);
        }
        if (!runId.equals(root.path("runId").asText(""))) {
            p.add("assessments.runId", "does not match the prepared run");
        }
        if (!corpus.version.equals(root.path("corpusVersion").asText(""))) {
            p.add("assessments.corpusVersion", "does not match the corpus");
        }
        if (!corpus.hash.equals(root.path("corpusHash").asText(""))) {
            p.add("assessments.corpusHash", "does not match the corpus content hash");
        }
        p.throwIfAny();
        AssessmentSet set = new AssessmentSet();
        List<JsonNode> items = EvalJson.array(p, "assessments.assessments", root.get("assessments"), 0, 2000);
        for (int i = 0; i < items.size(); i++) {
            JsonNode a = items.get(i);
            String path = "assessments[" + i + "]";
            if (!EvalJson.object(p, path, a, Set.of("scenarioId", "criterionId", "state", "assessor", "assessedAt",
                    "reason", "evidence"), Set.of())) {
                continue;
            }
            String sid = a.path("scenarioId").asText("");
            String cid = a.path("criterionId").asText("");
            JsonNode scenario = corpus.scenarios.get(sid);
            if (scenario == null) {
                p.add(path + ".scenarioId", "unknown scenario id");
                continue;
            }
            if (!corpus.criterionIds.contains(cid)) {
                p.add(path + ".criterionId", "unknown criterion id");
                continue;
            }
            if (!scenario.path("criteria").path(cid).path("applicable").asBoolean()) {
                p.add(path, "criterion " + cid + " is not applicable to " + sid + " and cannot be assessed");
                continue;
            }
            String state = a.path("state").asText("");
            if (!STATES.contains(state)) {
                p.add(path + ".state", "must be PASS, FAIL or BLOCKED (a human cannot mark a corpus-applicable criterion NOT_APPLICABLE)");
                continue;
            }
            JsonNode assessor = a.get("assessor");
            if (EvalJson.object(p, path + ".assessor", assessor, Set.of("name", "role"), Set.of())) {
                String name = EvalJson.text(p, path + ".assessor.name", assessor.get("name"), 200);
                String role = EvalJson.text(p, path + ".assessor.role", assessor.get("role"), 200);
                if ((name != null && AUTOMATED.matcher(name).matches()) || (role != null && AUTOMATED.matcher(role).matches())) {
                    p.add(path + ".assessor", "an identified human is required; automated or model assessors are not accepted");
                }
            }
            try {
                Instant.parse(a.path("assessedAt").asText(""));
            } catch (DateTimeParseException e) {
                p.add(path + ".assessedAt", "must be an ISO-8601 instant such as 2026-01-01T10:00:00Z");
            }
            EvalJson.text(p, path + ".reason", a.get("reason"), 2000);
            List<JsonNode> ev = EvalJson.array(p, path + ".evidence", a.get("evidence"), 0, 20);
            if ((state.equals("PASS") || state.equals("FAIL")) && ev.isEmpty()) {
                p.add(path + ".evidence", state + " needs at least one evidence reference");
            }
            boolean anyObservation = false;
            for (int j = 0; j < ev.size(); j++) {
                JsonNode e = ev.get(j);
                String ep = path + ".evidence[" + j + "]";
                if (!EvalJson.object(p, ep, e, Set.of("stage", "sequence", "note"), Set.of())) {
                    continue;
                }
                EvalJson.text(p, ep + ".note", e.get("note"), 1000);
                int seq = e.path("sequence").asInt(-1);
                String stage = e.path("stage").asText();
                JsonNode cited = obs.get(sid, stage, seq);
                if (cited == null) {
                    p.add(ep, "references an observation that does not exist");
                } else if (state.equals("PASS") || state.equals("FAIL")) {
                    if (!corpus.criterionStages.get(cid).contains(stage)) {
                        p.add(ep, "stage " + stage + " is not a relevant stage of criterion " + cid);
                    } else if (!cited.path("outcome").asText().equals("SUCCEEDED")) {
                        p.add(ep, "a " + state + " must rest on a succeeded observation; a failed or blocked one is not semantic proof");
                    } else {
                        anyObservation = true;
                    }
                } else {
                    anyObservation = true;
                }
            }
            if (state.equals("PASS") || state.equals("FAIL")) {
                if (!anyObservation) {
                    p.add(path, "a judgment must rest on at least one existing observation");
                }
                boolean required = false;
                for (String st : corpus.criterionStages.get(cid)) {
                    if (obs.scenariosWithData.contains(sid) && hasStage(obs, sid, st)) {
                        required = true;
                    }
                }
                if (!required) {
                    p.add(path, "no observation exists for the stages of " + cid);
                }
            }
            if (set.byKey.put(sid + "|" + cid, a) != null) {
                p.add(path, "duplicate assessment for " + sid + "/" + cid);
            }
        }
        p.throwIfAny();
        return set;
    }

    private static boolean hasStage(ObservationSet obs, String sid, String stage) {
        for (String k : obs.effective.keySet()) {
            if (k.startsWith(sid + "|" + stage + "|")) {
                return true;
            }
        }
        return false;
    }
}
