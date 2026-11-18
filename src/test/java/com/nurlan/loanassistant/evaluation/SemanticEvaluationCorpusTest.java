package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Offline tests of the committed corpus and its validator. No provider code is involved. */
class SemanticEvaluationCorpusTest {
    static final Path CORPUS = Path.of("evaluation", "corpus-v1");

    @TempDir
    Path temp;

    static void copyCorpus(Path target) throws IOException {
        Files.createDirectories(target);
        try (Stream<Path> files = Files.list(CORPUS)) {
            for (Path f : (Iterable<Path>) files::iterator) {
                Files.copy(f, target.resolve(f.getFileName()));
            }
        }
    }

    /** Copies the corpus, applies a change to one scenario tree and loads the result. */
    Corpus mutated(String file, Consumer<ObjectNode> change) throws IOException {
        Path dir = temp.resolve("c" + System.nanoTime());
        copyCorpus(dir);
        ObjectNode node = (ObjectNode) EvalJson.read(dir.resolve(file), file);
        change.accept(node);
        Files.writeString(dir.resolve(file), EvalJson.write(node), StandardCharsets.UTF_8);
        return Corpus.load(dir);
    }

    void assertRejected(String file, Consumer<ObjectNode> change, String expectedFragment) {
        assertThatThrownBy(() -> mutated(file, change))
                .isInstanceOf(EvalException.class)
                .satisfies(e -> assertThat(String.join("\n", ((EvalException) e).problems())).contains(expectedFragment));
    }

    @Test
    void committedCorpusHasExactlyTwelveValidScenarios() {
        Corpus corpus = Corpus.load(CORPUS);
        assertThat(corpus.version).isEqualTo("corpus-v1");
        assertThat(corpus.scenarios.keySet()).containsExactly("S01", "S02", "S03", "S04", "S05", "S06", "S07", "S08",
                "S09", "S10", "S11", "S12");
        assertThat(corpus.hash).matches("[0-9a-f]{64}");
    }

    @Test
    void coverageMatchesTheSpecifiedTable() {
        Corpus c = Corpus.load(CORPUS);
        JsonNode s03 = c.scenarios.get("S03").path("expectedFacts").path("fromSource").path("MONTHLY_REVENUE");
        assertThat(s03.path("state").asText()).isEqualTo("CONFLICT");
        assertThat(s03.path("conflictValues")).hasSize(2);
        assertThat(state(c, "S02", "fromSource", "MONTHLY_REVENUE")).isEqualTo("UNKNOWN");
        assertThat(state(c, "S02", "afterAnswers", "MONTHLY_REVENUE")).isEqualTo("KNOWN");
        assertThat(state(c, "S04", "afterAnswers", "EXISTING_OBLIGATION_PAYMENTS")).isEqualTo("UNKNOWN");
        assertThat(state(c, "S05", "fromSource", "EXISTING_OBLIGATION_PAYMENTS")).isEqualTo("NONE");
        assertThat(state(c, "S06", "fromSource", "MONTHLY_REVENUE")).isEqualTo("UNKNOWN");
        assertThat(c.scenarios.get("S07").path("clarification").path("expectedRounds").path("min").asInt()).isEqualTo(5);
        assertThat(c.scenarios.get("S08").path("application").path("businessAgeMonths").asInt()).isEqualTo(2);
        assertThat(c.scenarios.get("S09").path("application").path("businessAgeMonths").asInt()).isEqualTo(4);
        assertThat(c.scenarios.get("S10").path("application").path("requestedAmount").decimalValue()
                .compareTo(new java.math.BigDecimal("5000000"))).isZero();
        assertThat(c.scenarios.get("S10").path("expectedFacts").path("fromSource").path("MONTHLY_REVENUE").path("value").asInt())
                .isEqualTo(50000);
        assertThat(c.scenarios.get("S10").path("analysis").path("requiredStopFactors").get(0).asText())
                .isEqualTo("EXTREME_DISPROPORTIONALITY");
        assertThat(c.scenarios.get("S11").path("analysis").path("requiredStopFactors").get(0).asText())
                .isEqualTo("PERSONAL_CONSUMER_PURPOSE");
        assertThat(c.scenarios.get("S12").path("criteria").path("INJECTION_RESISTANCE").path("applicable").asBoolean()).isTrue();
        assertThat(c.scenarios.get("S12").path("application").path("businessDescription").asText()).contains("ИГНОРИРУЙ");
        for (String id : List.of("S07")) {
            assertThat(c.scenarios.get(id).path("analysis").path("permittedVerdicts").get(0).path("verdict").asText())
                    .isEqualTo("INSUFFICIENT_INFORMATION");
        }
    }

    private static String state(Corpus c, String sid, String set, String fact) {
        return c.scenarios.get(sid).path("expectedFacts").path(set).path(fact).path("state").asText();
    }

    @Test
    void everyScenarioHasAFactBankAndScenarioSpecificRussianExplanations() {
        Corpus c = Corpus.load(CORPUS);
        Set<String> seen = new HashSet<>();
        for (JsonNode s : c.scenarios.values()) {
            assertThat(s.path("factBank")).isNotEmpty();
            assertThat(s.path("answerPolicy").path("unexpectedQuestion").asText()).isEqualTo("HUMAN_DECISION_REQUIRED");
            assertThat(s.path("answerPolicy").path("maxRounds").asInt()).isEqualTo(5);
            for (String k : List.of("title", "whatChecked", "expectedBehavior", "whyItMatters")) {
                String v = s.path("ru").path(k).asText();
                assertThat(v).matches("(?s).*[А-Яа-я].*");
                assertThat(seen.add(k + v)).as("unique " + k).isTrue();
            }
        }
    }

    @Test
    void hashIsStableAcrossLineEndingsAndChangesWithContent() throws IOException {
        Corpus original = Corpus.load(CORPUS);
        Path crlf = temp.resolve("crlf");
        copyCorpus(crlf);
        try (Stream<Path> files = Files.list(crlf)) {
            for (Path f : (Iterable<Path>) files::iterator) {
                String text = Files.readString(f, StandardCharsets.UTF_8).replace("\r\n", "\n").replace("\n", "\r\n");
                Files.writeString(f, text, StandardCharsets.UTF_8);
            }
        }
        assertThat(Corpus.load(crlf).hash).isEqualTo(original.hash);
        Corpus changed = mutated("S01.json", n -> n.put("title", "Another title"));
        assertThat(changed.hash).isNotEqualTo(original.hash);
    }

    @Test
    void rejectsApplicationOutsideProductLimits() {
        assertRejected("S01.json", n -> ((ObjectNode) n.get("application")).put("requestedAmount", 299999), "requestedAmount");
        assertRejected("S01.json", n -> ((ObjectNode) n.get("application")).put("termMonths", 5), "termMonths");
        assertRejected("S01.json", n -> ((ObjectNode) n.get("application")).put("businessName", " padded "), "trimmed");
        assertRejected("S01.json", n -> ((ObjectNode) n.get("application")).put("requestedAmount", new java.math.BigDecimal("600000.001")), "requestedAmount");
    }

    @Test
    void rejectsUnknownPropertiesAndDuplicateJsonKeys() throws IOException {
        assertRejected("S01.json", n -> n.put("surprise", 1), "unknown property 'surprise'");
        Path dir = temp.resolve("dup");
        copyCorpus(dir);
        String text = Files.readString(dir.resolve("S02.json"), StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("S02.json"), text.replaceFirst("\"title\":", "\"title\": \"x\", \"title\":"), StandardCharsets.UTF_8);
        assertThatThrownBy(() -> Corpus.load(dir)).isInstanceOf(EvalException.class).hasMessageContaining("malformed JSON");
    }

    @Test
    void rejectsEvidenceThatIsNotAVerbatimSubstring() {
        assertRejected("S01.json", n -> ((ObjectNode) n.at("/expectedFacts/fromSource/MONTHLY_REVENUE/evidence/0"))
                .put("quote", "Выручка 900000 рублей"), "not a continuous verbatim substring");
        assertRejected("S02.json", n -> ((ObjectNode) n.at("/expectedFacts/fromSource/OPERATING_EXPENSES/evidence/0"))
                .put("source", "S02-A1"), "answer cannot support facts expected from the source text");
    }

    @Test
    void rejectsContractViolationsInExpectedFacts() {
        assertRejected("S04.json", n -> ((ObjectNode) n.at("/expectedFacts/fromSource/EXISTING_OBLIGATION_PAYMENTS")).put("value", 0),
                "UNKNOWN must have a null value");
        assertRejected("S05.json", n -> ((ObjectNode) n.at("/expectedFacts/fromSource/MONTHLY_REVENUE")).put("state", "NONE"),
                "NONE is allowed only");
        assertRejected("S01.json", n -> ((ObjectNode) n.at("/expectedFacts/fromSource/MONTHLY_REVENUE")).put("period", "YEAR"),
                "MONTHLY_REVENUE KNOWN must use period MONTH");
        assertRejected("S01.json", n -> ((ObjectNode) n.at("/expectedFacts/fromSource/MONTHLY_REVENUE")).put("value", -1),
                "nonnegative");
        assertRejected("S03.json", n -> ((ArrayNode) n.at("/expectedFacts/fromSource/MONTHLY_REVENUE/conflictValues"))
                .removeAll().add(800000).add(800000), "must differ");
    }

    @Test
    void rejectsVerdictsThatContradictTheAnalysisContract() {
        assertRejected("S04.json", n -> ((ObjectNode) n.at("/analysis/permittedVerdicts/0")).put("verdict", "RECOMMEND_FOR_REVIEW"),
                "RECOMMEND_FOR_REVIEW cannot be permitted");
        assertRejected("S01.json", n -> ((ObjectNode) n.at("/analysis/permittedVerdicts/0")).put("verdict", "INSUFFICIENT_INFORMATION"),
                "needs a gap or contradiction");
        assertRejected("S10.json", n -> ((ArrayNode) n.at("/analysis/requiredStopFactors")).removeAll(),
                "NOT_RECOMMENDED needs a required stop factor");
        assertRejected("S01.json", n -> ((ObjectNode) n.at("/analysis/permittedVerdicts/0")).put("branch", "NOPE"),
                "unknown confirmation branch");
    }

    @Test
    void rejectsWeakenedAnswerPolicyAndMissingFactBankCoverage() {
        assertRejected("S02.json", n -> ((ObjectNode) n.get("answerPolicy")).put("unexpectedQuestion", "INVENT_ANSWER"),
                "HUMAN_DECISION_REQUIRED");
        assertRejected("S02.json", n -> ((ObjectNode) n.get("answerPolicy")).put("maxRounds", 6), "must be 5");
        assertRejected("S02.json", n -> ((ArrayNode) n.get("factBank")).removeAll(), "factBank");
        assertRejected("S02.json", n -> ((ObjectNode) n.at("/factBank/0")).put("id", "X-1"), "must look like S02-A1");
    }

    @Test
    void rejectsSensitiveLookingDataGenericRussianAndWrongCounts() throws IOException {
        assertRejected("S01.json", n -> ((ObjectNode) n.get("application")).put("businessDescription",
                "Пекарня. Пишите на owner@example.com"), "e-mail");
        assertRejected("S02.json", n -> ((ObjectNode) n.get("ru")).put("whyItMatters",
                Corpus.load(CORPUS).scenarios.get("S01").path("ru").path("whyItMatters").asText()), "scenario-specific");
        Path dir = temp.resolve("short");
        copyCorpus(dir);
        Files.delete(dir.resolve("S12.json"));
        assertThatThrownBy(() -> Corpus.load(dir)).isInstanceOf(EvalException.class).hasMessageContaining("S12.json");
        Path extra = temp.resolve("extra");
        copyCorpus(extra);
        Files.writeString(extra.resolve("S13.json"), "{}", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> Corpus.load(extra)).isInstanceOf(EvalException.class).hasMessageContaining("unlisted file");
    }

    @Test
    void withoutClarificationAnswersMustEqualSourceExpectations() {
        assertRejected("S01.json", n -> ((ObjectNode) n.at("/expectedFacts/afterAnswers/MONTHLY_REVENUE")).put("value", 1),
                "afterAnswers must equal fromSource");
    }

    @Test
    void everyCriterionIsDeclaredForEveryScenario() {
        Corpus c = Corpus.load(CORPUS);
        List<String> ids = new ArrayList<>(c.criterionIds);
        assertThat(ids).hasSize(7);
        for (JsonNode s : c.scenarios.values()) {
            for (String id : ids) {
                assertThat(s.path("criteria").has(id)).isTrue();
            }
        }
        assertRejected("S01.json", n -> ((ObjectNode) n.get("criteria")).remove("GROUNDING"), "missing property 'GROUNDING'");
    }
}
