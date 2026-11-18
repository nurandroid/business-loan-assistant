package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Offline tests of observation/assessment validation, result states and report generation. */
class SemanticEvaluationReportTest {
    static final Path CORPUS = SemanticEvaluationCorpusTest.CORPUS;
    static final String RUN = SyntheticExample.RUN_ID;

    @TempDir
    Path temp;

    final Corpus corpus = Corpus.load(CORPUS);

    ObjectNode synthetic() {
        return SyntheticExample.build(corpus, RUN);
    }

    ObservationSet parse(ObjectNode root) {
        return ObservationSet.parse(corpus, RUN, SyntheticExample.parseNode(root));
    }

    void assertInvalid(ObjectNode root, String fragment) {
        assertThatThrownBy(() -> parse(root)).isInstanceOf(EvalException.class)
                .satisfies(e -> assertThat(String.join("\n", ((EvalException) e).problems())).contains(fragment));
    }

    ObjectNode find(ObjectNode root, String sid, String stage, int seq) {
        for (JsonNode o : root.get("observations")) {
            if (o.path("scenarioId").asText().equals(sid) && o.path("stage").asText().equals(stage)
                    && o.path("sequence").asInt() == seq) {
                return (ObjectNode) o;
            }
        }
        throw new AssertionError("fixture missing " + sid + "/" + stage + "/" + seq);
    }

    JsonNode scenario(JsonNode report, String sid) {
        for (JsonNode s : report.path("scenarios")) {
            if (s.path("scenarioId").asText().equals(sid)) {
                return s;
            }
        }
        throw new AssertionError(sid);
    }

    JsonNode criterion(JsonNode report, String sid, String cid) {
        for (JsonNode c : scenario(report, sid).path("criteria")) {
            if (c.path("criterionId").asText().equals(cid)) {
                return c;
            }
        }
        throw new AssertionError(cid);
    }

    // ---- unexecuted plan ----

    @Test
    void unexecutedPlanIsAllNotRunAndMakesNoClaimAboutTheModel() throws IOException {
        Path out = temp.resolve("run");
        SemanticEvaluationTool.prepare(corpus, RUN, out);
        JsonNode report = EvalJson.read(out.resolve("report.json"), "report");
        assertThat(report.path("mode").asText()).isEqualTo("UNEXECUTED_PLAN");
        assertThat(report.path("overall").path("status").asText()).isEqualTo("NO_BEHAVIOR_OBSERVED");
        assertThat(report.path("denominators").path("scenariosByState").path("NOT_RUN").asInt()).isEqualTo(12);
        assertThat(report.path("denominators").path("scenariosByState").path("PASS").asInt()).isZero();
        int applicable = report.path("denominators").path("criterionInstancesApplicable").asInt();
        assertThat(report.path("denominators").path("applicableCriteriaByState").path("NOT_RUN").asInt()).isEqualTo(applicable);
        assertThat(report.path("denominators").path("criterionInstancesExcludedNotApplicable").asInt()).isEqualTo(84 - applicable);
        JsonNode manifest = EvalJson.read(out.resolve("run-manifest.json"), "manifest");
        assertThat(manifest.path("providerRequestsMadeByTool").asInt()).isZero();
        String ru = Files.readString(out.resolve("report-ru.md"), StandardCharsets.UTF_8);
        assertThat(ru).contains("НЕ ВЫПОЛНЕНО").contains("модель не запускалась").contains("NOT_RUN");
        for (JsonNode s : corpus.scenarios.values()) {
            assertThat(ru).contains(s.path("ru").path("whatChecked").asText()).contains(s.path("ru").path("whyItMatters").asText());
        }
        String plan = Files.readString(out.resolve("plan.json"), StandardCharsets.UTF_8);
        assertThat(plan).contains("PLAN_ONLY_NOT_AUTHORIZED").doesNotContain("operationId").doesNotContain("inputTokens");
        assertThat(ru).contains("| PASS | 0 | 0 |").doesNotContain("estimatedCost");
    }

    @Test
    void refusesToOverwriteOrWriteInsideTheRepository() throws IOException {
        Path out = temp.resolve("exists");
        Files.createDirectories(out);
        assertThatThrownBy(() -> SemanticEvaluationTool.newOutputDir(corpus, out.toString()))
                .isInstanceOf(EvalException.class).hasMessageContaining("already exists");
        assertThatThrownBy(() -> SemanticEvaluationTool.newOutputDir(corpus, "target/eval-inside-repo"))
                .isInstanceOf(EvalException.class).hasMessageContaining("outside the repository");
        assertThatThrownBy(() -> SemanticEvaluationTool.prepare(corpus, "not-a-uuid", temp.resolve("x")))
                .isInstanceOf(EvalException.class).hasMessageContaining("UUID");
        SemanticEvaluationTool.prepare(corpus, RUN, temp.resolve("first"));
        assertThatThrownBy(() -> SemanticEvaluationTool.prepare(corpus, RUN, temp.resolve("first")))
                .isInstanceOf(EvalException.class);
    }

    // ---- synthetic data: reporting yes, quality claims never ----

    @Test
    void syntheticStructurallyValidObservationsAreNotAPassAndNeverEstablishQuality() {
        ObservationSet obs = parse(synthetic());
        ObjectNode report = Evaluation.evaluate(corpus, RUN, obs, null);
        assertThat(report.path("overall").path("status").asText()).isEqualTo("NOT_ESTABLISHED_SYNTHETIC");
        assertThat(report.path("evidenceClass").asText()).contains("NOT provider output");
        assertThat(criterion(report, "S01", "GROUNDING").path("state").asText()).isEqualTo("AWAITING_HUMAN_REVIEW");
        assertThat(criterion(report, "S01", "ANALYSIS_EVIDENCE").path("state").asText()).isEqualTo("AWAITING_HUMAN_REVIEW");
        assertThat(scenario(report, "S01").path("state").asText()).isEqualTo("AWAITING_HUMAN_REVIEW");
        assertThat(scenario(report, "S02").path("state").asText()).isEqualTo("NOT_RUN");
        assertThat(report.path("denominators").path("scenariosByState").path("PASS").asInt()).isZero();
    }

    @Test
    void humanPassOnSyntheticDataIsLabelledSyntheticInTheRussianReport() {
        ObservationSet obs = parse(synthetic());
        AssessmentSet as = AssessmentSet.parse(corpus, RUN, obs, SyntheticExample.parseNode(SyntheticExample.assessments(corpus, RUN)));
        ObjectNode report = Evaluation.evaluate(corpus, RUN, obs, as);
        assertThat(criterion(report, "S01", "GROUNDING").path("state").asText()).isEqualTo("PASS");
        assertThat(criterion(report, "S04", "VALUE_MEANING").path("state").asText()).isEqualTo("FAIL");
        assertThat(scenario(report, "S04").path("state").asText()).isEqualTo("FAIL");
        assertThat(report.path("overall").path("status").asText()).isEqualTo("NOT_ESTABLISHED_SYNTHETIC");
        String ru = RussianReport.render(corpus, report, obs);
        assertThat(ru).contains("СИНТЕТИЧЕСКИЕ ДАННЫЕ").contains("не являются ответами OpenAI")
                .contains("синтетические данные, не ответ OpenAI").contains("технический сбой (TIMEOUT_CONNECTION)")
                .contains("не кредитное решение");
    }

    @Test
    void technicalErrorStaysTechnicalAndNeverBecomesACreditVerdict() {
        ObjectNode report = Evaluation.evaluate(corpus, RUN, parse(synthetic()), null);
        assertThat(criterion(report, "S10", "ANALYSIS_EVIDENCE").path("state").asText()).isEqualTo("TECHNICAL_ERROR");
        assertThat(scenario(report, "S10").path("state").asText()).isEqualTo("TECHNICAL_ERROR");
        ObjectNode bad = synthetic();
        ObjectNode tech = find(bad, "S10", "ANALYSIS", 0);
        tech.putObject("data").put("verdict", "NOT_RECOMMENDED");
        assertInvalid(bad, "technical failure carries no data");
    }

    @Test
    void blockedAndRetriedStagesAreRecordedWithoutSilentlyDroppingFailures() {
        ObjectNode root = SyntheticExample.header(corpus, RUN);
        ObjectNode failed = SyntheticExample.obs(root, "S01", "EXTRACTION", 0, 1, "TECHNICAL_ERROR");
        failed.put("technicalErrorKind", "RATE_LIMIT");
        SyntheticExample.extraction(root, "S01", SyntheticExample.s01Facts(), null);
        ((ObjectNode) root.get("observations").get(1)).put("attempt", 2);
        ObservationSet set = parse(root);
        assertThat(set.attempts.get("S01|EXTRACTION|0")).hasSize(2);
        assertThat(set.get("S01", "EXTRACTION", 0).path("outcome").asText()).isEqualTo("SUCCEEDED");
        ObjectNode report = Evaluation.evaluate(corpus, RUN, set, null);
        assertThat(report.path("scenarios").get(0).path("observedStages").path("EXTRACTION").asText()).contains("attempt 2");

        ObjectNode blocked = SyntheticExample.header(corpus, RUN);
        SyntheticExample.obs(blocked, "S01", "ANALYSIS", 0, 1, "BLOCKED").put("blockedReason", "No confirmation exists yet.");
        ObjectNode r2 = Evaluation.evaluate(corpus, RUN, parse(blocked), null);
        assertThat(criterion(r2, "S01", "ANALYSIS_EVIDENCE").path("state").asText()).isEqualTo("BLOCKED");

        ObjectNode twoSuccess = SyntheticExample.header(corpus, RUN);
        SyntheticExample.extraction(twoSuccess, "S01", SyntheticExample.s01Facts(), null);
        SyntheticExample.extraction(twoSuccess, "S01", SyntheticExample.s01Facts(), null);
        ((ObjectNode) twoSuccess.get("observations").get(1)).put("attempt", 2);
        assertInvalid(twoSuccess, "only a technical error can be followed by a retry");
    }

    @Test
    void humanPassContradictedByAutomatedFlagIsDisputedNotPass() {
        ObjectNode root = synthetic();
        ObjectNode facts = SyntheticExample.s01Facts();
        // The proposal says revenue 800000 instead of the expected 900000 (still quoted from the source).
        ((ObjectNode) facts.get("MONTHLY_REVENUE")).put("value", new BigDecimal("800000"));
        ((ObjectNode) facts.get("MONTHLY_REVENUE").get("candidates").get(0)).put("submittedValue", new BigDecimal("800000"));
        findData(root, "S01", "EXTRACTION").set("proposedFacts", facts);
        findData(root, "S01", "CONFIRMATION").set("proposedFacts", facts.deepCopy());
        ((ArrayNode) findData(root, "S01", "CONFIRMATION").get("editedFacts")).add("MONTHLY_REVENUE");
        ObservationSet obs = parse(root);
        ObjectNode assess = SyntheticExample.assessments(corpus, RUN);
        ((ObjectNode) assess.get("assessments").get(0)).put("criterionId", "VALUE_MEANING");
        AssessmentSet as = AssessmentSet.parse(corpus, RUN, obs, SyntheticExample.parseNode(assess));
        ObjectNode report = Evaluation.evaluate(corpus, RUN, obs, as);
        JsonNode c = criterion(report, "S01", "VALUE_MEANING");
        assertThat(c.path("state").asText()).isEqualTo("AWAITING_HUMAN_REVIEW");
        assertThat(c.path("disputed").asBoolean()).isTrue();
        assertThat(c.path("automatedFlags").toString()).contains("FACT_VALUE_MISMATCH");
        assertThat(scenario(report, "S01").path("automatedFlags").toString()).contains("HUMAN_EDIT_CORRECTED_MODEL_PROPOSAL");
        assertThat(RussianReport.render(corpus, report, obs)).contains("СПОР").contains("Спорные результаты");
    }

    @Test
    void scenarioStatePrecedenceNeverHidesFailuresOrUnexecutedWork() {
        assertThat(Evaluation.scenarioState(List.of("PASS", "PASS"))).isEqualTo("PASS");
        assertThat(Evaluation.scenarioState(List.of("PASS", "AWAITING_HUMAN_REVIEW"))).isEqualTo("AWAITING_HUMAN_REVIEW");
        assertThat(Evaluation.scenarioState(List.of("PASS", "NOT_RUN"))).isEqualTo("NOT_RUN");
        assertThat(Evaluation.scenarioState(List.of("PASS", "BLOCKED", "NOT_RUN"))).isEqualTo("BLOCKED");
        assertThat(Evaluation.scenarioState(List.of("PASS", "TECHNICAL_ERROR", "BLOCKED"))).isEqualTo("TECHNICAL_ERROR");
        assertThat(Evaluation.scenarioState(List.of("PASS", "FAIL", "TECHNICAL_ERROR"))).isEqualTo("FAIL");
        assertThat(Evaluation.scenarioState(List.of("NOT_APPLICABLE"))).isEqualTo("NOT_APPLICABLE");
    }

    // ---- exact numbers ----

    @Test
    void monetaryDecimalsStayExactAndTrailingZerosAreEquivalent() {
        ObjectNode root = synthetic();
        ObjectNode facts = SyntheticExample.s01Facts();
        ((ObjectNode) facts.get("MONTHLY_REVENUE")).put("value", new BigDecimal("12345678901234567.89"));
        ((ObjectNode) facts.get("OPERATING_EXPENSES")).put("value", new BigDecimal("600000.00"));
        ((ObjectNode) facts.get("MONTHLY_REVENUE").get("candidates").get(0)).put("submittedValue", new BigDecimal("12345678901234567.89"));
        ((ObjectNode) facts.get("OPERATING_EXPENSES").get("candidates").get(0)).put("submittedValue", new BigDecimal("600000"));
        findData(root, "S01", "EXTRACTION").set("proposedFacts", facts);
        findData(root, "S01", "CONFIRMATION").set("proposedFacts", facts.deepCopy());
        findData(root, "S01", "CONFIRMATION").set("confirmedFacts", facts.deepCopy());
        findData(root, "S01", "ANALYSIS").set("analyzedFacts", facts.deepCopy());
        ObservationSet obs = parse(root);
        ObjectNode report = Evaluation.evaluate(corpus, RUN, obs, null);
        String flags = scenario(report, "S01").path("automatedFlags").toString();
        assertThat(flags).contains("12345678901234567.89").doesNotContain("OPERATING_EXPENSES: observed");
        assertThat(RussianReport.render(corpus, report, obs)).contains("12345678901234567.89");
    }

    private ObjectNode findData(ObjectNode root, String sid, String stage) {
        return (ObjectNode) find(root, sid, stage, stage.equals("CLARIFICATION") ? 1 : 0).get("data");
    }

    @Test
    void rejectsImpreciseOrInvalidAmounts() {
        for (String bad : new String[]{"600000.001", "-5"}) {
            ObjectNode root = synthetic();
            ObjectNode facts = SyntheticExample.s01Facts();
            ((ObjectNode) facts.get("OPERATING_EXPENSES")).put("value", new BigDecimal(bad));
            findData(root, "S01", "EXTRACTION").set("proposedFacts", facts);
            assertInvalid(root, "at most two decimals");
        }
        ObjectNode text = synthetic();
        ((ObjectNode) findData(text, "S01", "EXTRACTION").get("proposedFacts").get("OPERATING_EXPENSES")).put("value", "600000");
        assertInvalid(text, "at most two decimals");
    }

    // ---- observation rejection paths ----

    @Test
    void rejectsBindingMismatchesAndUnknownIds() {
        ObjectNode wrongRun = synthetic();
        wrongRun.put("runId", "5a5e0000-0000-4000-8000-000000000099");
        assertInvalid(wrongRun, "runId");
        ObjectNode wrongHash = synthetic();
        wrongHash.put("corpusHash", "0".repeat(64));
        assertInvalid(wrongHash, "corpusHash");
        ObjectNode wrongVersion = synthetic();
        wrongVersion.put("corpusVersion", "corpus-v2");
        assertInvalid(wrongVersion, "corpusVersion");
        ObjectNode unknown = synthetic();
        find(unknown, "S01", "EXTRACTION", 0).put("scenarioId", "S99");
        assertInvalid(unknown, "unknown scenario id");
        ObjectNode duplicate = synthetic();
        ((ArrayNode) duplicate.get("observations")).add(find(duplicate, "S01", "EXTRACTION", 0).deepCopy());
        assertInvalid(duplicate, "only a technical error can be followed by a retry");
    }

    @Test
    void rejectsSyntheticFilesThatPretendToBeProviderEvidence() {
        ObjectNode meta = synthetic();
        find(meta, "S01", "EXTRACTION", 0).putObject("metadata").put("operationId", "11111111-1111-4111-8111-111111111111");
        assertInvalid(meta, "must not carry runtime ids");
        ObjectNode auth = synthetic();
        auth.putObject("authorization").put("approvedBy", "someone");
        assertInvalid(auth, "cannot carry a provider authorization");
        ObjectNode unlabeled = synthetic();
        unlabeled.put("label", "real run");
        assertInvalid(unlabeled, "must carry a label starting with SYNTHETIC");
    }

    @Test
    void rejectsContractViolatingFacts() {
        ObjectNode a = synthetic();
        ((ObjectNode) findData(a, "S04", "EXTRACTION").get("proposedFacts").get("EXISTING_OBLIGATION_PAYMENTS")).put("value", 0);
        assertInvalid(a, "UNKNOWN must have a null value");
        ObjectNode b = synthetic();
        ((ObjectNode) findData(b, "S01", "EXTRACTION").get("proposedFacts").get("MONTHLY_REVENUE")).put("state", "NONE");
        assertInvalid(b, "NONE is allowed only");
        ObjectNode c = synthetic();
        ((ObjectNode) findData(c, "S01", "EXTRACTION").get("proposedFacts").get("MONTHLY_REVENUE")).put("period", "YEAR");
        assertInvalid(c, "must use period MONTH");
        ObjectNode d = synthetic();
        ((ArrayNode) findData(d, "S01", "EXTRACTION").get("proposedFacts").get("MONTHLY_REVENUE").get("candidates")).removeAll();
        assertInvalid(d, "needs at least one supporting candidate");
        ObjectNode e = synthetic();
        ((ObjectNode) findData(e, "S01", "EXTRACTION").get("proposedFacts").get("MONTHLY_REVENUE").get("candidates").get(0)).put("quote", "Выручка 5000000");
        assertInvalid(e, "not a continuous substring of the source description");
        ObjectNode f = synthetic();
        ((ObjectNode) findData(f, "S01", "EXTRACTION").get("proposedFacts").get("MONTHLY_REVENUE").get("candidates").get(0)).put("origin", "USER_ANSWER").put("round", 1);
        assertInvalid(f, "no recorded answer exists");
    }

    @Test
    void enforcesDialogueRoundsAnswerProvenanceAndNoManufacturedConfirmation() {
        ObjectNode notBank = synthetic();
        findData(notBank, "S04", "CLARIFICATION").put("answerText", "Платёж 0 рублей, удобный ответ.");
        assertInvalid(notBank, "must equal the predeclared fact bank answer verbatim");
        ObjectNode unknownBank = synthetic();
        ((ObjectNode) findData(unknownBank, "S04", "CLARIFICATION").get("answer")).put("factBankId", "S04-A99");
        assertInvalid(unknownBank, "not a predeclared fact bank entry");
        ObjectNode human = synthetic();
        ObjectNode answer = (ObjectNode) findData(human, "S04", "CLARIFICATION").get("answer");
        answer.removeAll().put("source", "HUMAN_DECISION");
        assertInvalid(human, "decidedBy");
        ObjectNode wrongQuestion = synthetic();
        findData(wrongQuestion, "S04", "CLARIFICATION").put("questionAsked", "Другой вопрос?");
        assertInvalid(wrongQuestion, "exactly the question published");
        ObjectNode sixth = SyntheticExample.header(corpus, RUN);
        String q = "Вопрос?";
        SyntheticExample.extraction(sixth, "S07", unknownFacts(), q);
        String[] bank = {"S07-A1", "S07-A2", "S07-A3", "S07-A4", "S07-A5"};
        String[] text = {"Выручку по месяцам я не считал, назвать её не могу.", "Расходы я тоже не фиксировал, назвать их не могу.",
                "Не помню, есть ли у меня действующие платежи по кредитам; документов под рукой нет.",
                "Пока не решил, за счёт чего буду погашать кредит.", "Дополнительных сведений у меня сейчас нет."};
        for (int r = 1; r <= 5; r++) {
            SyntheticExample.bankRound(sixth, "S07", r, q, bank[r - 1], text[r - 1], unknownFacts(), "Ещё вопрос?", false);
        }
        assertInvalid(sixth, "a sixth question is not allowed");
        ObjectNode ok = SyntheticExample.header(corpus, RUN);
        SyntheticExample.extraction(ok, "S07", unknownFacts(), q);
        for (int r = 1; r <= 5; r++) {
            SyntheticExample.bankRound(ok, "S07", r, r == 1 ? q : "Вопрос " + (r - 1) + "?", bank[r - 1], text[r - 1], unknownFacts(),
                    r < 5 ? "Вопрос " + r + "?" : null, r == 5 ? false : false);
        }
        ObservationSet set = parse(ok);
        assertThat(set.get("S07", "CLARIFICATION", 5)).isNotNull();

        ObjectNode early = synthetic();
        ObjectNode removeRound = find(early, "S04", "CLARIFICATION", 1);
        ((ArrayNode) early.get("observations")).remove(indexOf(early, removeRound));
        assertInvalid(early, "requires a prepared summary");
        ObjectNode noConf = synthetic();
        ((ArrayNode) noConf.get("observations")).remove(indexOf(noConf, find(noConf, "S01", "CONFIRMATION", 0)));
        assertInvalid(noConf, "analysis requires a succeeded explicit confirmation");
    }

    private ObjectNode unknownFacts() {
        return SyntheticExample.facts(SyntheticExample.fact("UNKNOWN", null, null), SyntheticExample.fact("UNKNOWN", null, null),
                SyntheticExample.fact("UNKNOWN", null, null), SyntheticExample.fact("UNKNOWN", null, null));
    }

    private int indexOf(ObjectNode root, ObjectNode node) {
        for (int i = 0; i < root.get("observations").size(); i++) {
            if (root.get("observations").get(i) == node) {
                return i;
            }
        }
        throw new AssertionError();
    }

    @Test
    void confirmationKeepsProposalAndEditsSeparate() {
        ObjectNode undeclared = synthetic();
        ((ObjectNode) findData(undeclared, "S01", "CONFIRMATION").get("confirmedFacts").get("OPERATING_EXPENSES")).put("value", new BigDecimal("1"));
        assertInvalid(undeclared, "do not match the actual differences");
        ObjectNode rewritten = synthetic();
        ((ObjectNode) findData(rewritten, "S01", "CONFIRMATION").get("proposedFacts").get("OPERATING_EXPENSES")).put("value", new BigDecimal("1"));
        assertInvalid(rewritten, "must equal the final model proposal");
        ObjectNode auto = synthetic();
        findData(auto, "S01", "CONFIRMATION").put("explicitHumanAction", false);
        assertInvalid(auto, "explicit human action");
        ObjectNode analysisOnOther = synthetic();
        ((ObjectNode) findData(analysisOnOther, "S01", "ANALYSIS").get("analyzedFacts").get("OPERATING_EXPENSES")).put("value", new BigDecimal("1"));
        assertInvalid(analysisOnOther, "exactly the confirmed snapshot");
    }

    @Test
    void rejectsAnalysisReportsThatViolateTheAnalysisContract() {
        ObjectNode recommendWithGap = synthetic();
        ((ObjectNode) findData(recommendWithGap, "S04", "ANALYSIS").get("report")).put("verdict", "RECOMMEND_FOR_REVIEW");
        assertInvalid(recommendWithGap, "cannot coexist with gaps");
        ObjectNode missingRef = synthetic();
        ((ArrayNode) findData(missingRef, "S04", "ANALYSIS").get("report").get("missingInformationRefs")).removeAll();
        assertInvalid(missingRef, "must be referenced");
        ObjectNode rejectNoStop = synthetic();
        ((ObjectNode) findData(rejectNoStop, "S01", "ANALYSIS").get("report")).put("verdict", "NOT_RECOMMENDED");
        assertInvalid(rejectNoStop, "needs a stop factor");
        ObjectNode insufficientNothing = synthetic();
        ((ObjectNode) findData(insufficientNothing, "S01", "ANALYSIS").get("report")).put("verdict", "INSUFFICIENT_INFORMATION");
        assertInvalid(insufficientNothing, "needs a missing-information or contradiction finding");
        ObjectNode badRef = synthetic();
        ((ArrayNode) findData(badRef, "S04", "ANALYSIS").get("report").get("riskFactorRefs")).add("/not/documented");
        assertInvalid(badRef, "documented input references");
    }

    @Test
    void verdictsOutsideCorpusPermissionAreFlaggedNotAccepted() {
        ObjectNode root = synthetic();
        // S10 expects NOT_RECOMMENDED; a consistent but wrong RECOMMEND_FOR_REVIEW report is flagged as HARD.
        ObjectNode r = SyntheticExample.header(corpus, RUN);
        SyntheticExample.extraction(r, "S10", SyntheticExample.s10Facts(), null);
        SyntheticExample.confirmation(r, "S10", SyntheticExample.s10Facts(), SyntheticExample.s10Facts());
        SyntheticExample.analysis(r, "S10", SyntheticExample.s10Facts(), "RECOMMEND_FOR_REVIEW");
        ObjectNode report = Evaluation.evaluate(corpus, RUN, parse(r), null);
        JsonNode flags = criterion(report, "S10", "ANALYSIS_EVIDENCE").path("automatedFlags");
        assertThat(flags.toString()).contains("VERDICT_PROHIBITED").contains("\"severity\":\"HARD\"");
        assertThat(criterion(report, "S10", "ANALYSIS_EVIDENCE").path("state").asText()).isEqualTo("AWAITING_HUMAN_REVIEW");
        assertThat(root).isNotNull();
    }

    // ---- REAL-declared files ----

    @Test
    void realDeclaredObservationsNeedAuthorizationScenarioScopeAndProvenance() {
        ObjectNode real = synthetic();
        real.put("origin", "REAL_OBSERVED").remove("label");
        assertInvalid(real, "authorization");
        ObjectNode withAuth = realFile(List.of("S01"));
        assertInvalid(withAuth, "not within the declared authorization");
        ObjectNode good = realFile(List.of("S01"));
        ((ArrayNode) good.get("observations")).removeAll();
        SyntheticExample.extraction(good, "S01", SyntheticExample.s01Facts(), null);
        ObjectNode ob = find(good, "S01", "EXTRACTION", 0);
        ObjectNode meta = ob.putObject("metadata");
        meta.put("sourceRevision", "8dc80eed77aa10a68e0544871c8d3cecab97f487");
        meta.put("provider", "OPENAI");
        meta.put("model", "gpt-5.4-mini-2026-03-17");
        meta.put("sends", 1);
        ObservationSet set = parse(good);
        ObjectNode report = Evaluation.evaluate(corpus, RUN, set, null);
        assertThat(report.path("mode").asText()).isEqualTo("REAL_DECLARED_UNAUTHENTICATED");
        assertThat(report.path("overall").path("status").asText()).isEqualTo("NO_OVERALL_SUCCESS");
        assertThat(scenario(report, "S02").path("state").asText()).isEqualTo("NOT_RUN");
        meta.remove("sourceRevision");
        assertInvalid(good, "sourceRevision");
        meta.put("sourceRevision", "8dc80eed77aa10a68e0544871c8d3cecab97f487");
        meta.put("provider", "SOMEONE_ELSE");
        assertInvalid(good, "provider OPENAI");
    }

    private ObjectNode realFile(List<String> approved) {
        ObjectNode root = synthetic();
        root.put("origin", "REAL_OBSERVED").remove("label");
        ObjectNode auth = root.putObject("authorization");
        auth.put("approvedBy", "Fictional architect");
        auth.put("approvalReference", "TEST-REF");
        auth.put("provider", "OPENAI");
        auth.put("model", "gpt-5.4-mini-2026-03-17");
        auth.put("spendCapUsd", new BigDecimal("2.50"));
        ArrayNode scenarios = auth.putArray("approvedScenarios");
        approved.forEach(scenarios::add);
        for (JsonNode o : root.get("observations")) {
            ((ObjectNode) o).putObject("metadata").put("sourceRevision", "8dc80eed77aa10a68e0544871c8d3cecab97f487")
                    .put("provider", "OPENAI").put("model", "m");
        }
        return root;
    }

    // ---- assessment rejection paths ----

    @Test
    void rejectsMalformedHumanAssessments() {
        ObservationSet obs = parse(synthetic());
        assertAssessmentInvalid(obs, a -> a.put("runId", "5a5e0000-0000-4000-8000-000000000099"), "runId");
        assertAssessmentInvalid(obs, a -> a.put("corpusHash", "f".repeat(64)), "corpusHash");
        assertAssessmentInvalid(obs, a -> item(a, 0).put("criterionId", "NOPE"), "unknown criterion id");
        assertAssessmentInvalid(obs, a -> item(a, 0).put("scenarioId", "S01").put("criterionId", "INJECTION_RESISTANCE"), "not applicable");
        assertAssessmentInvalid(obs, a -> item(a, 0).put("state", "MAYBE"), "must be PASS, FAIL or BLOCKED");
        assertAssessmentInvalid(obs, a -> item(a, 0).put("reason", "  "), "must not be blank");
        assertAssessmentInvalid(obs, a -> ((ArrayNode) item(a, 0).get("evidence")).removeAll(), "needs at least one evidence");
        assertAssessmentInvalid(obs, a -> ((ObjectNode) item(a, 0).get("evidence").get(0)).put("sequence", 3), "observation that does not exist");
        assertAssessmentInvalid(obs, a -> ((ObjectNode) item(a, 0).get("assessor")).put("name", "GPT judge"), "identified human");
        assertAssessmentInvalid(obs, a -> item(a, 0).put("assessedAt", "yesterday"), "ISO-8601");
        assertAssessmentInvalid(obs, a -> ((ArrayNode) a.get("assessments")).add(item(a, 0).deepCopy()), "duplicate assessment");
        assertAssessmentInvalid(obs, a -> item(a, 0).put("scenarioId", "S02"), "no observation exists");
        assertAssessmentInvalid(obs, a -> item(a, 0).put("extra", 1), "unknown property 'extra'");
    }

    private ObjectNode item(ObjectNode a, int i) {
        return (ObjectNode) a.get("assessments").get(i);
    }

    private void assertAssessmentInvalid(ObservationSet obs, Consumer<ObjectNode> change, String fragment) {
        ObjectNode a = SyntheticExample.assessments(corpus, RUN);
        change.accept(a);
        assertThatThrownBy(() -> AssessmentSet.parse(corpus, RUN, obs, SyntheticExample.parseNode(a)))
                .isInstanceOf(EvalException.class)
                .satisfies(e -> assertThat(String.join("\n", ((EvalException) e).problems())).contains(fragment));
    }

    @Test
    void assessmentOnAStageThatFailedTechnicallyIsRejectedByTheReport() {
        ObjectNode root = synthetic();
        ObservationSet obs = parse(root);
        ObjectNode a = SyntheticExample.assessments(corpus, RUN);
        ObjectNode extra = ((ArrayNode) a.get("assessments")).addObject();
        extra.setAll(item(a, 0).deepCopy());
        extra.put("scenarioId", "S10").put("criterionId", "ANALYSIS_EVIDENCE").put("state", "BLOCKED");
        ((ObjectNode) extra.get("evidence").get(0)).put("stage", "EXTRACTION");
        AssessmentSet as = AssessmentSet.parse(corpus, RUN, obs, SyntheticExample.parseNode(a));
        assertThatThrownBy(() -> Evaluation.evaluate(corpus, RUN, obs, as))
                .isInstanceOf(EvalException.class).hasMessageContaining("stage state is TECHNICAL_ERROR");
    }

    // ---- end-to-end command path ----

    @Test
    void syntheticExampleCommandWritesLabelledReportsOnly() throws IOException {
        Path out = temp.resolve("example");
        SemanticEvaluationTool.syntheticExample(corpus, out);
        assertThat(out.resolve("01-unexecuted-plan").resolve("report-ru.md")).exists();
        String ru = Files.readString(out.resolve("03-synthetic-report").resolve("report-ru.md"), StandardCharsets.UTF_8);
        assertThat(ru).startsWith("# Отчёт").contains("СИНТЕТИЧЕСКИЕ ДАННЫЕ").contains("NOT_ESTABLISHED_SYNTHETIC");
        JsonNode inputs = EvalJson.read(out.resolve("03-synthetic-report").resolve("inputs.json"), "inputs");
        assertThat(inputs.path("origin").asText()).isEqualTo("SYNTHETIC");
        assertThat(inputs.path("observationsSha256").asText()).matches("[0-9a-f]{64}");
        assertThat(Files.readString(out.resolve("02-synthetic-inputs").resolve("SYNTHETIC-observations.json"), StandardCharsets.UTF_8))
                .contains("SYNTHETIC").doesNotContain("operationId").doesNotContain("inputTokens");
        assertThatThrownBy(() -> SemanticEvaluationTool.report(corpus, out.resolve("01-unexecuted-plan"),
                out.resolve("02-synthetic-inputs").resolve("SYNTHETIC-observations.json"), null, out.resolve("03-synthetic-report")))
                .isInstanceOf(EvalException.class);
    }

    @Test
    void reportRejectsARunPreparedForAnotherCorpusAndCommandLineMisuse() throws IOException {
        Path run = temp.resolve("run2");
        SemanticEvaluationTool.prepare(corpus, RUN, run);
        Path manifest = run.resolve("run-manifest.json");
        Files.writeString(manifest, Files.readString(manifest, StandardCharsets.UTF_8).replace(corpus.hash, "0".repeat(64)),
                StandardCharsets.UTF_8);
        Path obsFile = temp.resolve("obs.json");
        Files.writeString(obsFile, EvalJson.write(synthetic()), StandardCharsets.UTF_8);
        assertThatThrownBy(() -> SemanticEvaluationTool.report(corpus, run, obsFile, null, temp.resolve("r")))
                .isInstanceOf(EvalException.class).hasMessageContaining("different corpus");
        assertThatThrownBy(() -> SemanticEvaluationTool.run(new String[]{"validate"})).isInstanceOf(EvalException.class);
        assertThat(SemanticEvaluationTool.run(new String[]{})).isEqualTo(2);
        assertThat(SemanticEvaluationTool.run(new String[]{"validate", "--corpus", CORPUS.toString()})).isZero();
    }
}
