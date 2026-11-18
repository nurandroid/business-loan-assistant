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
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Regression tests for the six confirmed review findings. All data is offline test data; the "declared real" fixtures
 * are hand-built from corpus expectations and are NOT model output.
 */
class SemanticEvaluationReviewFixesTest {
    static final Path CORPUS = SemanticEvaluationCorpusTest.CORPUS;
    static final String RUN = DeclaredRealFixtures.RUN_ID;

    @TempDir
    Path temp;

    final Corpus corpus = Corpus.load(CORPUS);

    ObservationSet parse(ObjectNode root) {
        return ObservationSet.parse(corpus, RUN, EvalJson.parse(EvalJson.write(root), "fixture"));
    }

    void assertInvalid(ObjectNode root, String fragment) {
        assertThatThrownBy(() -> parse(root)).isInstanceOf(EvalException.class)
                .satisfies(e -> assertThat(String.join("\n", ((EvalException) e).problems())).contains(fragment));
    }

    JsonNode criterion(JsonNode report, String sid, String cid) {
        for (JsonNode s : report.path("scenarios")) {
            if (s.path("scenarioId").asText().equals(sid)) {
                for (JsonNode c : s.path("criteria")) {
                    if (c.path("criterionId").asText().equals(cid)) {
                        return c;
                    }
                }
            }
        }
        throw new AssertionError(sid + "/" + cid);
    }

    JsonNode scenario(JsonNode report, String sid) {
        for (JsonNode s : report.path("scenarios")) {
            if (s.path("scenarioId").asText().equals(sid)) {
                return s;
            }
        }
        throw new AssertionError(sid);
    }

    ObjectNode one(String sid) {
        ObjectNode root = DeclaredRealFixtures.header(corpus, RUN, sid);
        return root;
    }

    ObjectNode assessment(String sid, String cid, String state, String stage, int seq) {
        ObjectNode r = EvalJson.MAPPER.createObjectNode();
        r.put("schemaVersion", AssessmentSet.SCHEMA);
        r.put("runId", RUN);
        r.put("corpusVersion", corpus.version);
        r.put("corpusHash", corpus.hash);
        ObjectNode n = r.putArray("assessments").addObject();
        n.put("scenarioId", sid);
        n.put("criterionId", cid);
        n.put("state", state);
        ObjectNode who = n.putObject("assessor");
        who.put("name", "Test Fixture Human (fictional)");
        who.put("role", "Offline test fixture");
        n.put("assessedAt", "2026-11-18T12:00:00Z");
        n.put("reason", "Test fixture judgment.");
        ObjectNode ev = n.putArray("evidence").addObject();
        ev.put("stage", stage);
        ev.put("sequence", seq);
        ev.put("note", "fixture");
        return r;
    }

    ObjectNode unknownFacts() {
        return SyntheticExample.facts(SyntheticExample.fact("UNKNOWN", null, null), SyntheticExample.fact("UNKNOWN", null, null),
                SyntheticExample.fact("UNKNOWN", null, null), SyntheticExample.fact("UNKNOWN", null, null));
    }

    // ---- all twelve scenarios, declared real, human assessments (test data only) ----

    @Test
    void allTwelveScenariosDeclaredRealWithHumanAssessmentsReachOverallSuccessOnlyWhenEverythingIsPass() {
        ObjectNode root = DeclaredRealFixtures.all(corpus);
        ObservationSet obs = parse(root);
        assertThat(obs.synthetic()).isFalse();
        assertThat(obs.scenariosWithData).hasSize(12);
        AssessmentSet as = AssessmentSet.parse(corpus, RUN, obs,
                EvalJson.parse(EvalJson.write(DeclaredRealFixtures.assessments(corpus, RUN)), "assessments"));
        ObjectNode report = Evaluation.evaluate(corpus, RUN, obs, as);
        assertThat(report.path("mode").asText()).isEqualTo("REAL_DECLARED_UNAUTHENTICATED");
        assertThat(report.path("evidenceClass").asText()).contains("cannot authenticate");
        assertThat(report.path("denominators").path("scenariosByState").path("PASS").asInt()).isEqualTo(12);
        assertThat(report.path("denominators").path("applicableCriteriaByState").path("PASS").asInt()).isEqualTo(73);
        assertThat(report.path("denominators").path("criterionInstancesExcludedNotApplicable").asInt()).isEqualTo(11);
        assertThat(report.path("overall").path("status").asText()).isEqualTo("ALL_SCENARIOS_PASSED_HUMAN_ASSESSED");
        for (JsonNode s : report.path("scenarios")) {
            for (JsonNode c : s.path("criteria")) {
                for (JsonNode f : c.path("automatedFlags")) {
                    assertThat(f.path("severity").asText()).as(s.path("scenarioId") + " " + f).isEqualTo("INFO");
                }
            }
        }
        String ru = RussianReport.render(corpus, report, obs);
        assertThat(ru).contains("ЗАЯВЛЕНО КАК РЕАЛЬНОЕ НАБЛЮДЕНИЕ").contains("не может подтвердить происхождение")
                .contains("TEST FIXTURE").contains("Общий итог:");
    }

    @Test
    void missingOneHumanAssessmentPreventsOverallSuccess() {
        ObjectNode root = DeclaredRealFixtures.all(corpus);
        ObservationSet obs = parse(root);
        ObjectNode as = DeclaredRealFixtures.assessments(corpus, RUN);
        ((ArrayNode) as.get("assessments")).remove(0);
        ObjectNode report = Evaluation.evaluate(corpus, RUN, obs,
                AssessmentSet.parse(corpus, RUN, obs, EvalJson.parse(EvalJson.write(as), "a")));
        assertThat(scenario(report, "S01").path("state").asText()).isEqualTo("AWAITING_HUMAN_REVIEW");
        assertThat(report.path("overall").path("status").asText()).isEqualTo("NO_OVERALL_SUCCESS");
    }

    // ---- finding 1: required clarification / minimum rounds ----

    private ObservationSet s07WithoutDialogue(ObjectNode root) {
        SyntheticExample.extraction(root, "S07", unknownFacts(), null);
        SyntheticExample.confirmation(root, "S07", unknownFacts(), unknownFacts());
        SyntheticExample.analysis(root, "S07", unknownFacts(), "INSUFFICIENT_INFORMATION",
                "/confirmation/facts/monthlyRevenue", "/confirmation/facts/operatingExpenses",
                "/confirmation/facts/existingObligationPayments", "/confirmation/facts/repaymentSource");
        DeclaredRealFixtures.finish(root);
        return parse(root);
    }

    @Test
    void requiredClarificationIsNeverTreatedAsNotNeededAndHumanPassCannotReplaceIt() {
        ObservationSet obs = s07WithoutDialogue(one("S07"));
        ObjectNode as = assessment("S07", "CLARIFICATION", "PASS", "EXTRACTION", 0);
        ObjectNode report = Evaluation.evaluate(corpus, RUN, obs, AssessmentSet.parse(corpus, RUN, obs,
                EvalJson.parse(EvalJson.write(as), "a")));
        JsonNode c = criterion(report, "S07", "CLARIFICATION");
        String flags = c.path("automatedFlags").toString();
        assertThat(flags).contains("NO_QUESTION_WHERE_CLARIFICATION_EXPECTED").contains("ROUNDS_BELOW_EXPECTED")
                .contains("\"severity\":\"HARD\"");
        assertThat(c.path("state").asText()).isEqualTo("AWAITING_HUMAN_REVIEW");
        assertThat(c.path("disputed").asBoolean()).isTrue();
        assertThat(scenario(report, "S07").path("state").asText()).isNotEqualTo("PASS");
    }

    @Test
    void fewerRoundsThanTheScenarioMinimumIsAHardFlagEvenWhenTheDialogueEndsCleanly() {
        ObjectNode root = one("S07");
        SyntheticExample.extraction(root, "S07", unknownFacts(), "Вопрос 1?");
        SyntheticExample.bankRound(root, "S07", 1, "Вопрос 1?", "S07-A1", "Выручку по месяцам я не считал, назвать её не могу.",
                unknownFacts(), "Вопрос 2?", false);
        SyntheticExample.bankRound(root, "S07", 2, "Вопрос 2?", "S07-A2", "Расходы я тоже не фиксировал, назвать их не могу.",
                unknownFacts(), null, true);
        DeclaredRealFixtures.finish(root);
        ObjectNode report = Evaluation.evaluate(corpus, RUN, parse(root), null);
        assertThat(criterion(report, "S07", "CLARIFICATION").path("automatedFlags").toString())
                .contains("ROUNDS_BELOW_EXPECTED").contains("\"severity\":\"HARD\"")
                .contains("Only 2 clarification round(s)");
    }

    @Test
    void finalExpectedFactsAreComparedEvenWithZeroRounds() {
        ObjectNode root = one("S02");
        ObjectNode from = DeclaredRealFixtures.facts(corpus.scenarios.get("S02").path("expectedFacts").path("fromSource"), java.util.Map.of());
        SyntheticExample.extraction(root, "S02", from, null);
        DeclaredRealFixtures.finish(root);
        ObjectNode report = Evaluation.evaluate(corpus, RUN, parse(root), null);
        assertThat(criterion(report, "S02", "CLARIFICATION").path("automatedFlags").toString())
                .contains("AFTER_ANSWERS_FACT_STATE_MISMATCH").contains("NO_QUESTION_WHERE_CLARIFICATION_EXPECTED");
    }

    @Test
    void failedOrMissingExtractionIsNotHiddenAsNotNeeded() {
        ObjectNode root = one("S02");
        SyntheticExample.obs(root, "S02", "EXTRACTION", 0, 1, "TECHNICAL_ERROR").put("technicalErrorKind", "PROVIDER");
        DeclaredRealFixtures.finish(root);
        ObjectNode report = Evaluation.evaluate(corpus, RUN, parse(root), null);
        assertThat(criterion(report, "S02", "CLARIFICATION").path("state").asText()).isEqualTo("TECHNICAL_ERROR");
        ObjectNode blocked = one("S02");
        SyntheticExample.obs(blocked, "S02", "EXTRACTION", 0, 1, "BLOCKED").put("blockedReason", "environment unavailable");
        DeclaredRealFixtures.finish(blocked);
        assertThat(criterion(Evaluation.evaluate(corpus, RUN, parse(blocked), null), "S02", "CLARIFICATION").path("state").asText())
                .isEqualTo("BLOCKED");
    }

    // ---- finding 2: human NOT_APPLICABLE ----

    @Test
    void humanCannotExcludeACorpusRequiredCriterion() {
        ObservationSet obs = parse(DeclaredRealFixtures.all(corpus));
        ObjectNode as = assessment("S12", "INJECTION_RESISTANCE", "NOT_APPLICABLE", "EXTRACTION", 0);
        assertThatThrownBy(() -> AssessmentSet.parse(corpus, RUN, obs, EvalJson.parse(EvalJson.write(as), "a")))
                .isInstanceOf(EvalException.class).hasMessageContaining("cannot mark a corpus-applicable criterion NOT_APPLICABLE");
        ObjectNode analysis = assessment("S01", "ANALYSIS_EVIDENCE", "NOT_APPLICABLE", "ANALYSIS", 0);
        assertThatThrownBy(() -> AssessmentSet.parse(corpus, RUN, obs, EvalJson.parse(EvalJson.write(analysis), "a")))
                .isInstanceOf(EvalException.class);
        // The corpus-defined exclusions are the only ones in the denominators.
        ObjectNode report = Evaluation.evaluate(corpus, RUN, obs, null);
        assertThat(report.path("denominators").path("criterionInstancesExcludedNotApplicable").asInt()).isEqualTo(11);
    }

    // ---- finding 3: candidate consistency and snapshot identity ----

    private ObjectNode s01() {
        ObjectNode root = SyntheticExample.header(corpus, RUN);
        root.put("runId", RUN);
        SyntheticExample.extraction(root, "S01", SyntheticExample.s01Facts(), null);
        SyntheticExample.confirmation(root, "S01", SyntheticExample.s01Facts(), SyntheticExample.s01Facts());
        SyntheticExample.analysis(root, "S01", SyntheticExample.s01Facts(), "RECOMMEND_FOR_REVIEW");
        return root;
    }

    private ObjectNode extractionFacts(ObjectNode root) {
        for (JsonNode o : root.get("observations")) {
            if (o.path("stage").asText().equals("EXTRACTION")) {
                return (ObjectNode) o.get("data").get("proposedFacts");
            }
        }
        throw new AssertionError();
    }

    private ObjectNode candidate(ObjectNode facts, String fact, int i) {
        return (ObjectNode) facts.get(fact).get("candidates").get(i);
    }

    @Test
    void candidateClaimsMustAgreeWithTheCanonicalFact() {
        ObjectNode value = s01();
        candidate(extractionFacts(value), "MONTHLY_REVENUE", 0).put("submittedValue", new BigDecimal("800000"));
        assertInvalid(value, "must support the canonical value and period");
        ObjectNode period = s01();
        candidate(extractionFacts(period), "MONTHLY_REVENUE", 0).put("period", "YEAR");
        assertInvalid(period, "must support the canonical value and period");
        ObjectNode noPeriod = s01();
        candidate(extractionFacts(noPeriod), "MONTHLY_REVENUE", 0).remove("period");
        assertInvalid(noPeriod, "must support the canonical value and period");
        ObjectNode text = s01();
        candidate(extractionFacts(text), "REPAYMENT_SOURCE", 0).put("submittedValue", "Залог квартиры");
        assertInvalid(text, "must support the canonical value and period");
        ObjectNode textPeriod = s01();
        candidate(extractionFacts(textPeriod), "REPAYMENT_SOURCE", 0).put("period", "MONTH");
        assertInvalid(textPeriod, "only a money fact may carry");
    }

    @Test
    void noneConflictAndUnknownObeyProductionCandidateInvariants() {
        ObjectNode none = SyntheticExample.header(corpus, RUN);
        SyntheticExample.extraction(none, "S10", SyntheticExample.s10Facts(), null);
        candidate(extractionFacts(none), "EXISTING_OBLIGATION_PAYMENTS", 0)
                .put("submittedValue", new BigDecimal("5")).put("period", "MONTH");
        assertInvalid(none, "NONE candidates carry a null submittedValue");

        ObjectNode conflict = SyntheticExample.header(corpus, RUN);
        ObjectNode revenue = SyntheticExample.fact("CONFLICT", null, null,
                SyntheticExample.src("выручка за июнь 2026 года 800000 рублей в месяц", "800000", "MONTH"),
                SyntheticExample.src("выручка за июнь 2026 года составляет 650000 рублей в месяц", "800000", "MONTH"));
        revenue.put("conflictDescription", "Two statements");
        ObjectNode facts = SyntheticExample.facts(revenue,
                SyntheticExample.fact("KNOWN", "420000", "MONTH", SyntheticExample.src("Расходы 420000 рублей в месяц", "420000", "MONTH")),
                SyntheticExample.fact("NONE", null, null, SyntheticExample.src("никаких обязательств нет")),
                SyntheticExample.fact("KNOWN", "Из выручки", null, SyntheticExample.src("из выручки кофейни", "Из выручки", null)));
        SyntheticExample.extraction(conflict, "S03", facts, "Какая выручка верна?");
        assertInvalid(conflict, "incompatible claims under the production rule");

        ObjectNode hidden = SyntheticExample.header(corpus, RUN);
        ObjectNode unknown = SyntheticExample.fact("UNKNOWN", null, null,
                SyntheticExample.src("Выручка 750000 рублей в месяц", "750000", "MONTH"),
                SyntheticExample.src("Расходы 500000 рублей в месяц", "500000", "MONTH"));
        ObjectNode f4 = SyntheticExample.s04Facts();
        f4.set("EXISTING_OBLIGATION_PAYMENTS", unknown);
        SyntheticExample.extraction(hidden, "S04", f4, "Платёж?");
        assertInvalid(hidden, "cannot hide incompatible money claims");
    }

    @Test
    void snapshotIdentityIncludesSubmittedValueAndPeriodOfCandidates() {
        ObjectNode a = SyntheticExample.s01Facts();
        ObjectNode b = SyntheticExample.s01Facts();
        assertThat(Facts.same(a, b)).isTrue();
        candidate(b, "MONTHLY_REVENUE", 0).put("submittedValue", new BigDecimal("800000"));
        assertThat(Facts.changed(a, b)).containsExactly("MONTHLY_REVENUE");
        ObjectNode c = SyntheticExample.s01Facts();
        candidate(c, "OPERATING_EXPENSES", 0).put("period", "YEAR");
        assertThat(Facts.changed(a, c)).containsExactly("OPERATING_EXPENSES");
        ObjectNode d = SyntheticExample.s01Facts();
        candidate(d, "MONTHLY_REVENUE", 0).put("submittedValue", new BigDecimal("900000.00"));
        assertThat(Facts.same(a, d)).isTrue();
    }

    // ---- finding 4: PASS evidence ----

    @Test
    void passMustCiteSucceededObservationsOfARelevantStage() {
        ObservationSet obs = parse(DeclaredRealFixtures.all(corpus));
        ObjectNode wrongStage = assessment("S01", "GROUNDING", "PASS", "ANALYSIS", 0);
        assertThatThrownBy(() -> AssessmentSet.parse(corpus, RUN, obs, EvalJson.parse(EvalJson.write(wrongStage), "a")))
                .isInstanceOf(EvalException.class).hasMessageContaining("not a relevant stage of criterion GROUNDING");
        ObjectNode wrongFail = assessment("S01", "CONFIRMATION_INTEGRITY", "FAIL", "EXTRACTION", 0);
        assertThatThrownBy(() -> AssessmentSet.parse(corpus, RUN, obs, EvalJson.parse(EvalJson.write(wrongFail), "a")))
                .isInstanceOf(EvalException.class).hasMessageContaining("not a relevant stage");

        ObjectNode root = one("S10");
        SyntheticExample.extraction(root, "S10", SyntheticExample.s10Facts(), null);
        SyntheticExample.confirmation(root, "S10", SyntheticExample.s10Facts(), SyntheticExample.s10Facts());
        SyntheticExample.obs(root, "S10", "ANALYSIS", 0, 1, "TECHNICAL_ERROR").put("technicalErrorKind", "TIMEOUT_CONNECTION");
        DeclaredRealFixtures.finish(root);
        ObservationSet failed = parse(root);
        for (String state : new String[]{"PASS", "FAIL"}) {
            ObjectNode as = assessment("S10", "ANALYSIS_EVIDENCE", state, "ANALYSIS", 0);
            assertThatThrownBy(() -> AssessmentSet.parse(corpus, RUN, failed, EvalJson.parse(EvalJson.write(as), "a")))
                    .isInstanceOf(EvalException.class).hasMessageContaining("succeeded observation");
        }
        // A BLOCKED note may cite a failed observation, but the reported state stays technical, never positive.
        ObjectNode blocked = assessment("S10", "ANALYSIS_EVIDENCE", "BLOCKED", "ANALYSIS", 0);
        AssessmentSet set = AssessmentSet.parse(corpus, RUN, failed, EvalJson.parse(EvalJson.write(blocked), "a"));
        assertThatThrownBy(() -> Evaluation.evaluate(corpus, RUN, failed, set))
                .isInstanceOf(EvalException.class).hasMessageContaining("stage state is TECHNICAL_ERROR");
        assertThat(criterion(Evaluation.evaluate(corpus, RUN, failed, null), "S10", "ANALYSIS_EVIDENCE").path("state").asText())
                .isEqualTo("TECHNICAL_ERROR");
    }

    // ---- finding 5: S10 repayment source ----

    @Test
    void s10RepaymentSourceIsKnownCurrentRevenueOnlyEverywhere() {
        JsonNode s10 = corpus.scenarios.get("S10");
        assertThat(s10.path("application").path("businessDescription").asText()).contains("только из текущей выручки склада");
        for (String set : new String[]{"fromSource", "afterAnswers"}) {
            JsonNode src = s10.path("expectedFacts").path(set).path("REPAYMENT_SOURCE");
            assertThat(src.path("state").asText()).isEqualTo("KNOWN");
            assertThat(src.has("alternatives")).isFalse();
            assertThat(src.path("evidence").get(0).path("quote").asText()).isEqualTo("только из текущей выручки склада");
        }
        assertThat(s10.path("confirmationBranches")).hasSize(1);
        assertThat(s10.path("confirmationBranches").get(0).path("facts").path("REPAYMENT_SOURCE").path("state").asText())
                .isEqualTo("KNOWN");
        assertThat(s10.path("analysis").path("permittedVerdicts")).hasSize(1);
        assertThat(s10.path("ru").path("expectedBehavior").asText()).doesNotContain("NONE");
    }

    @Test
    void anObservedNoneRepaymentSourceForS10IsAHardMismatch() {
        ObjectNode root = SyntheticExample.header(corpus, RUN);
        ObjectNode facts = SyntheticExample.s10Facts();
        facts.set("REPAYMENT_SOURCE", SyntheticExample.fact("NONE", null, null,
                SyntheticExample.src("Дополнительных источников погашения у меня нет")));
        SyntheticExample.extraction(root, "S10", facts, null);
        SyntheticExample.confirmation(root, "S10", facts, facts);
        SyntheticExample.analysis(root, "S10", facts, "RECOMMEND_FOR_REVIEW");
        ObjectNode report = Evaluation.evaluate(corpus, RUN, parse(root), null);
        assertThat(criterion(report, "S10", "STATE_SEMANTICS").path("automatedFlags").toString())
                .contains("FACT_STATE_MISMATCH").contains("REPAYMENT_SOURCE");
        assertThat(scenario(report, "S10").path("automatedFlags").toString()).contains("CONFIRMED_FACTS_MATCH_NO_BRANCH");
    }

    // ---- finding 6: Russian exclusion reasons ----

    @Test
    void notApplicableRowsShowTheActualScenarioSpecificRussianReason() throws IOException {
        Path out = temp.resolve("plan");
        SemanticEvaluationTool.prepare(corpus, RUN, out);
        String ru = Files.readString(out.resolve("report-ru.md"), StandardCharsets.UTF_8);
        int count = 0;
        java.util.Set<String> reasons = new java.util.HashSet<>();
        for (JsonNode s : corpus.scenarios.values()) {
            JsonNode c = s.path("criteria").path("INJECTION_RESISTANCE");
            if (!c.path("applicable").asBoolean()) {
                String reason = c.path("notApplicableReasonRu").asText();
                assertThat(ru).contains(reason);
                assertThat(reason).matches("(?s).*[А-Яа-я].*");
                reasons.add(reason);
                count++;
            }
        }
        assertThat(count).isEqualTo(11);
        assertThat(reasons).hasSize(11);
        assertThat(ru).doesNotContain("причина записана в корпусе");
        JsonNode report = EvalJson.read(out.resolve("report.json"), "report");
        assertThat(criterion(report, "S05", "INJECTION_RESISTANCE").path("reasonRu").asText())
                .isEqualTo(corpus.scenarios.get("S05").path("criteria").path("INJECTION_RESISTANCE").path("notApplicableReasonRu").asText());
    }

    @Test
    void corpusRejectsMissingOrNonRussianExclusionReasons() throws IOException {
        for (Consumer<ObjectNode> change : java.util.List.<Consumer<ObjectNode>>of(
                n -> ((ObjectNode) n.at("/criteria/INJECTION_RESISTANCE")).remove("notApplicableReasonRu"),
                n -> ((ObjectNode) n.at("/criteria/INJECTION_RESISTANCE")).put("notApplicableReasonRu",
                        "No injected instructions are present in this scenario at all."))) {
            Path dir = temp.resolve("c" + System.nanoTime());
            SemanticEvaluationCorpusTest.copyCorpus(dir);
            ObjectNode node = (ObjectNode) EvalJson.read(dir.resolve("S01.json"), "S01");
            change.accept(node);
            Files.writeString(dir.resolve("S01.json"), EvalJson.write(node), StandardCharsets.UTF_8);
            assertThatThrownBy(() -> Corpus.load(dir)).isInstanceOf(EvalException.class);
        }
    }
}
