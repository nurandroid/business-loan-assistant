package com.nurlan.loanassistant.ai;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.node.ObjectNode;
import okhttp3.EventListener;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TASK-038. Every provider response is HAND-WRITTEN TEST INPUT served by a loopback stub: these checks verify
 * application behaviour with supplied responses, not live model behaviour.
 */
class DialogueConflictAndCaptureTest {
    static final String S03_SOURCE = "Выручка за июнь составила 900000 рублей в месяц. Выручка за июнь составила 650000 рублей в месяц.";
    static final String S03_ANSWER = "Верная выручка за июнь — 650000 рублей в месяц, цифра 900000 указана ошибочно.";
    static final String S07_ANSWER = "Не могу выбрать, какая из двух цифр выручки верна.";
    static final String PAYLOAD = "FICTIONAL-CAPTURE-PAYLOAD-5c1d";

    final OpenAiBusinessFactsExtractorTest stub = new OpenAiBusinessFactsExtractorTest();
    @TempDir Path dir;

    @BeforeEach void start() throws Exception { stub.start(); }
    @AfterEach void stop() { stub.stop(); }

    FactDialogueInput s03() {
        return new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT, 7, S03_SOURCE, 1,
                List.of(new FactDialogueInput.Round(1, "Какая выручка за июнь верна?", S03_ANSWER)), FactDialogueContract.FACTS_ONLY);
    }
    FactDialogueInput s07() {
        return new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT, 7, S03_SOURCE, 1,
                List.of(new FactDialogueInput.Round(1, "Какая выручка за июнь верна?", S07_ANSWER)), FactDialogueContract.FACTS_ONLY);
    }
    OpenAiFactDialogueAdapter adapter(DialogueOutputCapture capture) {
        return OpenAiFactDialogueAdapter.forLocalTests(stub.url, Duration.ofSeconds(2), Duration.ofSeconds(5), EventListener.NONE, capture);
    }
    OpenAiFactDialogueAdapter adapter() { return adapter(DialogueOutputCapture.disabled()); }

    static ObjectNode cand(String origin, Integer round, Object value, String period, String quote) {
        var c = OpenAiBusinessFactsExtractorTest.candidate(value, period, quote).put("origin", origin);
        if (round == null) c.putNull("round"); else c.put("round", round);
        return c;
    }
    static ObjectNode withRevenue(ObjectNode revenue) {
        var w = OpenAiBusinessFactsExtractorTest.factsOnlyResponse();
        ((ObjectNode) w.path("result").path("facts")).set("monthlyRevenue", revenue);
        return w;
    }
    static ObjectNode revenueKnown(ObjectNode candidate) {
        var f = OpenAiBusinessFactsExtractorTest.unknown(true).put("state", "KNOWN").put("value", new BigDecimal("650000")).put("period", "MONTH");
        f.withArray("candidates").add(candidate);
        return f;
    }
    static ObjectNode revenueConflict() {
        var f = OpenAiBusinessFactsExtractorTest.unknown(true).put("state", "CONFLICT")
                .put("conflictDescription", "В описании названы две разные выручки за июнь");
        f.withArray("candidates").add(cand("SOURCE_TEXT", null, new BigDecimal("900000"), "MONTH", "900000 рублей в месяц"));
        f.withArray("candidates").add(cand("SOURCE_TEXT", null, new BigDecimal("650000"), "MONTH", "650000 рублей в месяц"));
        return f;
    }
    FactDialogueResult run(ObjectNode wire, FactDialogueInput in) throws Exception {
        stub.ok(wire.toString());
        return adapter().process(in);
    }
    ExtractionException rejected(ObjectNode wire, FactDialogueInput in, OpenAiFactDialogueAdapter adapter) throws Exception {
        stub.ok(wire.toString());
        int before = stub.requests.size();
        var thrown = org.junit.jupiter.api.Assertions.assertThrows(ExtractionException.class, () -> adapter.process(in));
        assertThat(stub.requests.size()).isEqualTo(before + 1);
        assertThat(thrown.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE);
        return thrown;
    }

    @Test void instructionV7IsSentWithSchemaV2AndTheV5FileStaysHistorical() throws Exception {
        assertThat(FactDialogueContract.FACTS_ONLY.instructionVersion()).isEqualTo("v7");
        assertThat(FactDialogueContract.FACTS_ONLY.schemaVersion()).isEqualTo("v2");
        assertThat(FactDialogueContract.QUESTION_AND_READINESS.instructionVersion()).isEqualTo("v4");
        assertThat(FactDialogueContract.QUESTION_AND_READINESS.schemaVersion()).isEqualTo("v1");
        String v5 = OpenAiFactDialogueAdapterTest.res("fact-dialogue-instruction-v5.txt");
        String v7 = OpenAiFactDialogueAdapterTest.res("fact-dialogue-instruction-v7.txt");
        assertThat(v7).isNotEqualTo(v5).contains("disavows the conflicting claim").contains("exact contiguous substring")
                .contains("empty candidate list").contains("never add question or sufficient fields")
                .doesNotContain("conservatively retain both in CONFLICT");
        var result = run(withRevenue(revenueConflict()), s07());
        assertThat(result.metadata().instructionVersion()).isEqualTo("v7");
        assertThat(result.metadata().schemaVersion()).isEqualTo("v2");
        var req = stub.requests.getFirst();
        assertThat(req.path("instructions").asText()).isEqualTo(v7);
        assertThat(req.path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v2");
    }

    @Test void explicitCorrectionResolvesS03ToKnownWithTheAnswerAsEvidence() throws Exception {
        var answer = cand("USER_ANSWER", 1, new BigDecimal("650000"), "MONTH", "Верная выручка за июнь — 650000 рублей в месяц");
        var result = run(withRevenue(revenueKnown(answer)), s03());
        var revenue = result.result().facts().monthlyRevenue();
        assertThat(revenue.state()).isEqualTo(BusinessFacts.State.KNOWN);
        assertThat(revenue.value()).isEqualByComparingTo("650000");
        assertThat(revenue.period()).isEqualTo(BusinessFacts.Period.MONTH);
        assertThat(revenue.candidates()).singleElement().satisfies(c -> {
            assertThat(c.origin()).isEqualTo(BusinessFacts.Origin.USER_ANSWER);
            assertThat(c.round()).isEqualTo(1);
            assertThat(S03_ANSWER).contains(c.quote());
        });
        // the original description, which still holds both claims, is what the provider received
        var sent = OpenAiBusinessFactsExtractorTest.JSON.readTree(stub.requests.getFirst().path("input").asText());
        assertThat(sent.path("businessDescription").asText()).isEqualTo(S03_SOURCE);
        assertThat(sent.path("history").get(0).path("answer").asText()).isEqualTo(S03_ANSWER);
    }

    @Test void unresolvedS07KeepsConflictWithBothOriginalCitations() throws Exception {
        var result = run(withRevenue(revenueConflict()), s07());
        var revenue = result.result().facts().monthlyRevenue();
        assertThat(revenue.state()).isEqualTo(BusinessFacts.State.CONFLICT);
        assertThat(revenue.value()).isNull();
        assertThat(revenue.candidates()).hasSize(2).allSatisfy(c -> {
            assertThat(c.origin()).isEqualTo(BusinessFacts.Origin.SOURCE_TEXT);
            assertThat(S03_SOURCE).contains(c.quote());
        });
        assertThat(revenue.candidates()).extracting(c -> ((BigDecimal) c.submittedValue()).intValue()).containsExactlyInAnyOrder(900000, 650000);
    }

    static final String S11Y_SOURCE = "Занимаюсь уборкой офисов. Выручка 120000 рублей в месяц. Остальные данные по расходам и обязательствам я пока не собирал. Деньги нужны мне лично для семьи, не для бизнеса.";
    static final String S11Y_ANSWER_1 = "Расходы я пока не подсчитывал, назвать их не могу.";
    static final String S11Y_ANSWER_2 = "Платежи по кредитам сейчас назвать не могу.";
    static final String S11Y_PURPOSE = "Деньги нужны мне лично для семьи, не для бизнеса.";

    FactDialogueInput s11yRoundTwo() {
        return new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT, 7, S11Y_SOURCE, 2,
                List.of(new FactDialogueInput.Round(1, "Укажите операционные расходы?", S11Y_ANSWER_1),
                        new FactDialogueInput.Round(2, "Есть ли действующие кредиты?", S11Y_ANSWER_2)), FactDialogueContract.FACTS_ONLY);
    }
    static ObjectNode s11yObligations(int round) {
        var f = OpenAiBusinessFactsExtractorTest.unknown(true);
        f.withArray("candidates").add(cand("USER_ANSWER", round, null, null, S11Y_ANSWER_2));
        return f;
    }
    static ObjectNode withFact(ObjectNode wire, String name, ObjectNode fact) {
        ((ObjectNode) wire.path("result").path("facts")).set(name, fact);
        return wire;
    }

    /**
     * TASK-039. The rejected S11Y payload cited the round-2 answer with round 1. These supplied responses establish the
     * application side: the wrong round stays rejected and the correct round is accepted.
     */
    @Test void s11yRoundTwoAnswerQuoteNeedsRoundTwo() throws Exception {
        var wrong = rejected(withFact(OpenAiBusinessFactsExtractorTest.factsOnlyResponse(), "existingObligationPayments", s11yObligations(1)),
                s11yRoundTwo(), adapter());
        assertThat(wrong.reason()).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
        var right = run(withFact(OpenAiBusinessFactsExtractorTest.factsOnlyResponse(), "existingObligationPayments", s11yObligations(2)), s11yRoundTwo());
        assertThat(right.result().facts().existingObligationPayments().state()).isEqualTo(BusinessFacts.State.UNKNOWN);
        assertThat(right.result().facts().existingObligationPayments().candidates()).singleElement()
                .satisfies(c -> assertThat(c.round()).isEqualTo(2));
    }

    @Test void purposeAloneLeavesRepaymentUnknownAndAnExplicitAnswerSupportsNone() throws Exception {
        var beforeAbsence = s11yRoundTwo();
        var unknown = run(OpenAiBusinessFactsExtractorTest.factsOnlyResponse(), beforeAbsence).result().facts().repaymentSource();
        assertThat(unknown.state()).isEqualTo(BusinessFacts.State.UNKNOWN);
        assertThat(unknown.value()).isNull();
        assertThat(unknown.candidates()).isEmpty();

        String noSource = "Источника для погашения нет.";
        var history = List.of(beforeAbsence.history().get(0), beforeAbsence.history().get(1),
                new FactDialogueInput.Round(3, "Из чего вы планируете погашать кредит?", noSource));
        var afterAbsence = new FactDialogueInput(beforeAbsence.attemptId(), beforeAbsence.dataVersion(),
                beforeAbsence.businessDescription(), 3, history, beforeAbsence.contract());
        var noneProposal = OpenAiBusinessFactsExtractorTest.unknown(false).put("state", "NONE");
        noneProposal.withArray("candidates").add(cand("USER_ANSWER", 3, null, null, noSource));
        var none = run(withFact(OpenAiBusinessFactsExtractorTest.factsOnlyResponse(), "repaymentSource", noneProposal),
                afterAbsence).result().facts().repaymentSource();
        assertThat(none.state()).isEqualTo(BusinessFacts.State.NONE);
        assertThat(none.value()).isNull();
        assertThat(none.candidates()).singleElement().satisfies(c -> {
            assertThat(c.origin()).isEqualTo(BusinessFacts.Origin.USER_ANSWER);
            assertThat(c.round()).isEqualTo(3);
            assertThat(c.quote()).isEqualTo(noSource);
            assertThat(c.submittedValue()).isNull();
            assertThat(c.period()).isNull();
        });

        String instructions = stub.requests.getLast().path("instructions").asText();
        assertThat(instructions).contains("supplies no repayment-source evidence and must not be cited as a repayment-source candidate")
                .contains("use UNKNOWN if the description and accepted answers give no other information about repayment")
                .contains("an explicit answer that no repayment source exists, which supports NONE");
    }

    @Test void javaChecksPurposeQuoteMembershipWithoutInferringItsMeaning() throws Exception {
        // Java checks only that the quote exists in the description; it cannot tell that a purpose statement is no
        // repayment source. That distinction rests on the instruction (and a later live check).
        var purposeAsSource = OpenAiBusinessFactsExtractorTest.unknown(false).put("state", "KNOWN").put("value", "для семьи, не для бизнеса");
        purposeAsSource.withArray("candidates").add(cand("SOURCE_TEXT", null, "для семьи, не для бизнеса", null, S11Y_PURPOSE));
        var accepted = run(withFact(OpenAiBusinessFactsExtractorTest.factsOnlyResponse(), "repaymentSource", purposeAsSource), s11yRoundTwo());
        assertThat(accepted.result().facts().repaymentSource().state()).isEqualTo(BusinessFacts.State.KNOWN);
    }

    @Test void identicalAnswersCanCiteTheirOwnRoundsForDifferentFacts() throws Exception {
        String answer = "Не знаю.";
        var history = List.of(new FactDialogueInput.Round(1, "Каковы операционные расходы?", answer),
                new FactDialogueInput.Round(2, "Из чего вы планируете погашать кредит?", answer));
        var input = new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT, 7, "Занимаюсь уборкой офисов.",
                2, history, FactDialogueContract.FACTS_ONLY);
        var expenses = OpenAiBusinessFactsExtractorTest.unknown(true);
        expenses.withArray("candidates").add(cand("USER_ANSWER", 1, null, null, answer));
        var repayment = OpenAiBusinessFactsExtractorTest.unknown(false);
        repayment.withArray("candidates").add(cand("USER_ANSWER", 2, null, null, answer));
        var wire = withFact(OpenAiBusinessFactsExtractorTest.factsOnlyResponse(), "operatingExpenses", expenses);
        withFact(wire, "repaymentSource", repayment);
        var facts = run(wire, input).result().facts();
        assertThat(facts.operatingExpenses().candidates()).singleElement().satisfies(c -> {
            assertThat(c.round()).isEqualTo(1);
            assertThat(c.quote()).isEqualTo(answer);
        });
        assertThat(facts.repaymentSource().candidates()).singleElement().satisfies(c -> {
            assertThat(c.round()).isEqualTo(2);
            assertThat(c.quote()).isEqualTo(answer);
        });

        String instructions = stub.requests.getFirst().path("instructions").asText();
        assertThat(instructions).contains("select the history entry whose answer supports the fact in the context of its question, even when the same text appears in other rounds")
                .contains("Copy that entry's \"number\" into the candidate's \"round\" and check that the quote is an exact substring of that entry's \"answer\"");
    }

    @Test void citationsMustBeExactAndTiedToTheirOwnSource() throws Exception {
        // exact contiguous substring: accepted
        run(withRevenue(revenueKnown(cand("USER_ANSWER", 1, new BigDecimal("650000"), "MONTH", "650000 рублей в месяц, цифра 900000"))), s03());
        // near-matches: changed spelling, punctuation, case or spacing are rejected
        for (String nearMiss : List.of("650000 рублей в месяц, цифра 900000 указана ошибочно!", "650000  рублей в месяц",
                "верная выручка за июнь — 650000 рублей в месяц", "Верная выручка за июнь - 650000 рублей в месяц")) {
            var thrown = rejected(withRevenue(revenueKnown(cand("USER_ANSWER", 1, new BigDecimal("650000"), "MONTH", nearMiss))), s03(), adapter());
            assertThat(thrown.reason()).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
        }
        // an exact quote of the description cited as the answer, and an answer quote cited as the description
        var wrongAnswer = rejected(withRevenue(revenueKnown(cand("USER_ANSWER", 1, new BigDecimal("650000"), "MONTH", "Выручка за июнь составила 650000 рублей в месяц."))), s03(), adapter());
        assertThat(wrongAnswer.reason()).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
        var wrongSource = rejected(withRevenue(revenueKnown(cand("SOURCE_TEXT", null, new BigDecimal("650000"), "MONTH", "Верная выручка за июнь — 650000 рублей в месяц"))), s03(), adapter());
        assertThat(wrongSource.reason()).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
        // an exact quote that exists only in a different answer
        var twoAnswers = new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT, 7, S03_SOURCE, 2,
                List.of(new FactDialogueInput.Round(1, "Q1?", S07_ANSWER), new FactDialogueInput.Round(2, "Q2?", S03_ANSWER)), FactDialogueContract.FACTS_ONLY);
        var wrongRound = rejected(withRevenue(revenueKnown(cand("USER_ANSWER", 1, new BigDecimal("650000"), "MONTH", "Верная выручка за июнь — 650000 рублей в месяц"))), twoAnswers, adapter());
        assertThat(wrongRound.reason()).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
        run(withRevenue(revenueKnown(cand("USER_ANSWER", 2, new BigDecimal("650000"), "MONTH", "Верная выручка за июнь — 650000 рублей в месяц"))), twoAnswers);
    }

    ObjectNode rejectedWire() {
        return withRevenue(revenueKnown(cand("USER_ANSWER", 1, new BigDecimal("650000"), "MONTH", "not present " + PAYLOAD)));
    }

    List<Path> artifacts() throws Exception {
        try (var files = Files.list(dir)) { return files.toList(); }
    }

    @Test void enabledCaptureSavesTheExactRejectedOutputAndCorrelatesIt() throws Exception {
        var wire = rejectedWire();
        stub.ok(wire.toString());
        var capture = DialogueOutputCapture.enabled(dir);
        var thrown = org.junit.jupiter.api.Assertions.assertThrows(ExtractionException.class, () -> adapter(capture).process(s03()));
        assertThat(thrown.reason()).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
        assertThat(thrown.toString()).doesNotContain(PAYLOAD);
        assertThat(artifacts()).singleElement().satisfies(file -> {
            String name = file.getFileName().toString();
            assertThat(name).startsWith(OpenAiBusinessFactsExtractorTest.ATTEMPT + "-round1-CITATION_MEMBERSHIP-").endsWith(".txt");
            assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(wire.toString());
        });
        // the saved text is the provider's own text, byte for byte, without reformatting (here: the request's text field)
        // a second identical failure writes a separate file
        stub.ok(wire.toString());
        org.junit.jupiter.api.Assertions.assertThrows(ExtractionException.class, () -> adapter(capture).process(s03()));
        assertThat(artifacts()).hasSize(2);
    }

    @Test void validatorBoundaryCapturesTextExactlyIncludingMalformedJson() throws Exception {
        var capture = DialogueOutputCapture.enabled(dir);
        String raw = "  {\"capacityExceeded\": false,\n  \"result\": " + PAYLOAD + " }  ";
        assertThatThrownBy(() -> FactDialogueResponseValidator.validate(raw, s03(),
                new ExtractionMetadata("m", "v7", "v2", Duration.ZERO, 1, null, null), capture))
                .isInstanceOfSatisfying(ExtractionException.class, e -> assertThat(e.reason()).isEqualTo(DialogueValidationReason.JSON_SYNTAX));
        assertThat(artifacts()).singleElement().satisfies(file -> {
            assertThat(file.getFileName().toString()).contains("-JSON_SYNTAX-");
            assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(raw);
        });
    }

    @Test void disabledCaptureAndSuccessfulResponsesCreateNoArtifact() throws Exception {
        // the same failure with capture disabled (default, including the public constructor path)
        rejected(rejectedWire(), s03(), adapter());
        // successful responses are never captured even when capture is enabled
        stub.ok(withRevenue(revenueConflict()).toString());
        adapter(DialogueOutputCapture.enabled(dir)).process(s07());
        assertThat(artifacts()).isEmpty();
        assertThat(DialogueOutputCapture.disabled().isEnabled()).isFalse();
    }

    @Test void writeFailureKeepsTheOriginalFailureSendCountAndLogsOnlySafeMetadata() throws Exception {
        var logger = (Logger) LoggerFactory.getLogger(DialogueOutputCapture.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            Path vanishing = Files.createDirectory(dir.resolve("gone"));
            var capture = DialogueOutputCapture.enabled(vanishing);
            Files.delete(vanishing);
            var failed = rejected(rejectedWire(), s03(), adapter(capture));
            var baseline = rejected(rejectedWire(), s03(), adapter());
            assertThat(failed.kind()).isEqualTo(baseline.kind());
            assertThat(failed.reason()).isEqualTo(baseline.reason());
            assertThat(failed.metadata().sends()).isEqualTo(baseline.metadata().sends()).isEqualTo(1);
            assertThat(failed.getMessage()).isEqualTo(baseline.getMessage());
            assertThat(appender.list).isNotEmpty();
            for (var event : appender.list) {
                String text = event.getFormattedMessage() + event.getThrowableProxy();
                assertThat(text).doesNotContain(PAYLOAD).doesNotContain(dir.toString());
            }
        } finally { logger.detachAppender(appender); }
    }

    /** Text above the validator's 262144-unit limit that still fits the approved byte bound reaches capture, reason intact. */
    @Test void textBoundsRejectionWithinTheByteBoundIsCapturedThroughTheAdapter() throws Exception {
        var capture = DialogueOutputCapture.enabled(dir);
        String longText = "x".repeat(262145);
        stub.ok(longText);
        var thrown = org.junit.jupiter.api.Assertions.assertThrows(ExtractionException.class, () -> adapter(capture).process(s03()));
        assertThat(thrown.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE);
        assertThat(thrown.reason()).isEqualTo(DialogueValidationReason.TEXT_BOUNDS);
        assertThat(thrown.metadata().sends()).isEqualTo(1);
        assertThat(artifacts()).singleElement().satisfies(file -> {
            assertThat(file.getFileName().toString()).contains("-TEXT_BOUNDS-");
            assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(longText);
        });
    }

    @Test void capacityEnvelopeIsCapturedAndKeepsItsReason() throws Exception {
        var capture = DialogueOutputCapture.enabled(dir);
        var wire = OpenAiBusinessFactsExtractorTest.JSON.createObjectNode().put("capacityExceeded", true);
        wire.putNull("result");
        stub.ok(wire.toString());
        var thrown = org.junit.jupiter.api.Assertions.assertThrows(ExtractionException.class, () -> adapter(capture).process(s03()));
        assertThat(thrown.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE);
        assertThat(thrown.reason()).isEqualTo(DialogueValidationReason.CAPACITY);
        assertThat(artifacts()).singleElement().satisfies(file -> {
            assertThat(file.getFileName().toString()).contains("-CAPACITY-");
            assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(wire.toString());
        });
    }

    /** Beyond the byte bound nothing is written; this is separate from an oversized HTTP response, which never reaches validation. */
    @Test void outputAboveTheByteBoundAndOversizedHttpResponsesCreateNoArtifact() throws Exception {
        var capture = DialogueOutputCapture.enabled(dir);
        String huge = "x".repeat(DialogueOutputCapture.MAX_BYTES + 1);
        assertThatThrownBy(() -> FactDialogueResponseValidator.validate(huge, s03(),
                new ExtractionMetadata("m", "v7", "v2", Duration.ZERO, 1, null, null), capture))
                .isInstanceOfSatisfying(ExtractionException.class, e -> assertThat(e.reason()).isEqualTo(DialogueValidationReason.TEXT_BOUNDS));
        // multi-byte text: the byte size, not the character count, is bounded
        String wide = "я".repeat(DialogueOutputCapture.MAX_BYTES / 2 + 1);
        assertThatThrownBy(() -> FactDialogueResponseValidator.validate(wide, s03(),
                new ExtractionMetadata("m", "v7", "v2", Duration.ZERO, 1, null, null), capture)).isInstanceOf(ExtractionException.class);
        assertThat(artifacts()).isEmpty();
        // raw HTTP body above 2 MiB is rejected by the transport before any output text exists
        stub.ok("y".repeat(DialogueOutputCapture.MAX_BYTES + 1024));
        int before = stub.requests.size();
        assertThatThrownBy(() -> adapter(capture).process(s03())).isInstanceOf(ExtractionException.class);
        assertThat(stub.requests.size()).isEqualTo(before + 1);
        assertThat(artifacts()).isEmpty();
    }

    /** A write interrupted after some bytes leaves no final artifact and no temporary file; the failure and send count are unchanged. */
    @Test void interruptedWriteLeavesNoFinalArtifactOrTemporaryFile() throws Exception {
        var written = new java.util.concurrent.atomic.AtomicInteger();
        var capture = DialogueOutputCapture.enabled(dir, (temp, bytes) -> {
            Files.write(temp, java.util.Arrays.copyOf(bytes, bytes.length / 2));
            written.set(bytes.length / 2);
            assertThat(Files.exists(temp)).isTrue();
            throw new java.io.IOException("disk full " + PAYLOAD);
        });
        var failed = rejected(rejectedWire(), s03(), adapter(capture));
        var baseline = rejected(rejectedWire(), s03(), adapter());
        assertThat(written.get()).isPositive();
        assertThat(failed.reason()).isEqualTo(baseline.reason()).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
        assertThat(failed.metadata().sends()).isEqualTo(baseline.metadata().sends()).isEqualTo(1);
        assertThat(failed.toString()).doesNotContain(PAYLOAD);
        assertThat(artifacts()).isEmpty();
    }

    @Test void successfulWriteLeavesOnlyTheFinalArtifact() throws Exception {
        var capture = DialogueOutputCapture.enabled(dir);
        rejected(rejectedWire(), s03(), adapter(capture));
        assertThat(artifacts()).singleElement().satisfies(f -> assertThat(f.getFileName().toString()).doesNotStartWith(".").endsWith(".txt"));
    }

    /** The same per-file byte cap applies to the raw UTF-16LE format. */
    @Test void rawUtf16FormatIsBoundedByTheSameByteCap() throws Exception {
        var capture = DialogueOutputCapture.enabled(dir);
        var meta = new ExtractionMetadata("m", "v7", "v2", Duration.ZERO, 1, null, null);
        String over = "y".repeat(DialogueOutputCapture.MAX_BYTES / 2) + "\ud800";   // (MAX/2 + 1) units = MAX + 2 bytes
        assertThatThrownBy(() -> FactDialogueResponseValidator.validate(over, s03(), meta, capture)).isInstanceOf(ExtractionException.class);
        assertThat(artifacts()).isEmpty();
        String fits = "y".repeat(1000) + "\ud800";
        assertThatThrownBy(() -> FactDialogueResponseValidator.validate(fits, s03(), meta, capture)).isInstanceOf(ExtractionException.class);
        assertThat(artifacts()).singleElement().satisfies(f -> assertThat(Files.size(f)).isEqualTo(2002));
    }

    /** A link or junction whose target lies inside a Git checkout is refused; the decision uses the real destination. */
    @Test void linkedDestinationInsideACheckoutIsRefused() throws Exception {
        Path checkout = Files.createDirectory(dir.resolve("checkout2"));
        Files.createDirectory(checkout.resolve(".git"));
        Path target = Files.createDirectory(checkout.resolve("captured"));
        Path outside = Files.createDirectory(dir.resolve("outside"));
        Path link = outside.resolve("link");
        boolean linked = false;
        try { Files.createSymbolicLink(link, target); linked = true; }
        catch (java.io.IOException | UnsupportedOperationException | SecurityException noPrivilege) { /* try a junction */ }
        if (!linked && System.getProperty("os.name").toLowerCase().contains("win")) {
            Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString()).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            linked = p.waitFor() == 0 && Files.isDirectory(link);
        }
        Assertions.assertTrue(linked, "neither a symbolic link nor a junction could be created in the isolated test directory");
        assertThat(link.toRealPath()).isEqualTo(target.toRealPath());
        assertThatThrownBy(() -> DialogueOutputCapture.enabled(link)).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(link.toString()).hasMessageNotContaining(target.toString());
        // a link to a directory outside any checkout is accepted and writes to the resolved destination
        Path safe = Files.createDirectory(dir.resolve("safe-target"));
        Path safeLink = outside.resolve("safe-link");
        if (Files.isSymbolicLink(link)) Files.createSymbolicLink(safeLink, safe);
        else {
            Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", safeLink.toString(), safe.toString()).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes(); p.waitFor();
        }
        assertThat(DialogueOutputCapture.enabled(safeLink).isEnabled()).isTrue();
    }

    @Test void captureConfigurationIsRestricted() throws Exception {
        assertThatThrownBy(() -> DialogueOutputCapture.enabled(null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> DialogueOutputCapture.enabled(Path.of("relative-dir"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> DialogueOutputCapture.enabled(dir.resolve("missing"))).isInstanceOf(IllegalStateException.class);
        // a directory inside a Git checkout is refused
        Path checkout = Files.createDirectory(dir.resolve("checkout"));
        Files.createDirectory(checkout.resolve(".git"));
        Path inside = Files.createDirectory(checkout.resolve("out"));
        assertThatThrownBy(() -> DialogueOutputCapture.enabled(inside)).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(inside.toString());
        // application configuration: opt-in requires REAL mode, and the default creates a disabled capture
        var config = new AiExtractionConfiguration();
        assertThatThrownBy(() -> config.factDialogueAdapter("DEMO", "", true, dir.toString())).isInstanceOf(IllegalStateException.class);
        assertThat(config.factDialogueAdapter("DEMO", "", false, "")).isInstanceOf(DemoFactDialogueAdapter.class);
        assertThat(config.factDialogueAdapter("REAL", "fictional-key", false, "")).isInstanceOf(OpenAiFactDialogueAdapter.class);
        assertThat(config.factDialogueAdapter("REAL", "fictional-key", true, dir.toString())).isInstanceOf(OpenAiFactDialogueAdapter.class);
        assertThatThrownBy(() -> config.factDialogueAdapter("REAL", "fictional-key", true, "")).isInstanceOf(IllegalStateException.class);
    }
}
