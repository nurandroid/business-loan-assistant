package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.nurlan.loanassistant.ai.*;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

/** Same public-contract scenarios with a controlled REAL adapter, never a network provider. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="loan.ai.mode=REAL")
class FactDialogueRaceIntegrationTest extends FactDialogueHttpIntegrationTest {
    @MockitoBean FactDialogueAdapter adapter;
    @MockitoBean MonthlyRevenueExtractor monthly;
    @Override String expectedInstructionVersion(){return FactDialogueContract.FACTS_ONLY.instructionVersion();}
    @Override String expectedSchemaVersion(){return FactDialogueContract.FACTS_ONLY.schemaVersion();}
    @BeforeEach void localAdapter() {
        reset(adapter);
        when(monthly.extract(any())).thenReturn(new ExtractionResult(null,null,new ExtractionMetadata(null,"v1","v1",Duration.ZERO,0,null,null)));
        reset(adapter); when(adapter.process(any())).thenAnswer(call -> new DemoFactDialogueAdapter().process(call.getArgument(0)));
        jdbc.execute("TRUNCATE TABLE ai_extractions CASCADE");
        jdbc.update("UPDATE ai_budget SET limit_usd=5 WHERE id=1");
    }
    private void expire(UUID operation) {
        // Test-only database time travel, on one transaction-scoped connection;
        // production guards remain enabled for all ordinary connections.
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c -> {
            boolean auto=c.getAutoCommit();c.setAutoCommit(false);
            try(var s=c.createStatement();var p=c.prepareStatement("UPDATE ai_extractions SET created_at=clock_timestamp()-interval '61 seconds' WHERE operation_id=?")) {
                s.execute("SET LOCAL session_replication_role=replica");p.setObject(1,operation);p.executeUpdate();c.commit();
            } catch(java.sql.SQLException ex) {c.rollback();throw ex;} finally {c.setAutoCommit(auto);}
            return null;
        });
    }
    @Test void runningReplayBusyNoGetRecoveryAndLateCompletionCannotOverwriteRetry()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.INCOMPLETE);String k=key();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        reset(adapter); when(adapter.process(any())).thenAnswer(call -> {entered.countDown();if(!release.await(15,TimeUnit.SECONDS))throw new IllegalStateException();return new DemoFactDialogueAdapter().process(call.getArgument(0));});
        try(var pool=Executors.newSingleThreadExecutor()) {
            var first=pool.submit(()->advance(path,k));
            try {
                assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();var active=advance(path,k);assertThat(active.statusCode()).isEqualTo(202);
                assertThat(advance(path,key()).statusCode()).isEqualTo(409);
                String app=path.substring(0,path.indexOf("/fact-attempts"));
                assertThat(send("POST",app+"/ai-extractions","{\"dataVersion\":1}",key()).statusCode()).isEqualTo(409);
                assertThat(send("PUT",app,FactAttemptHttpIntegrationTest.draft().put("businessDescription",DemoFactDialogueAdapter.INCOMPLETE).put("expectedDataVersion",1).put("industry","changed").toString(),key()).statusCode()).isEqualTo(409);
                UUID operation=UUID.fromString(body(active).path("operations").get(0).path("operationId").asText());expire(operation);
                var get=send("GET",path,null,null);assertThat(body(get).path("operations").get(0).path("status").asText()).isEqualTo("RUNNING");
                assertThat(send("GET",app+"/ai-extractions/"+operation,null,null).statusCode()).isEqualTo(404);
                assertThat(jdbc.queryForObject("SELECT status FROM ai_extractions WHERE operation_id=?",String.class,operation)).isEqualTo("RUNNING");
                // Recovery commits even though the new business request fails version validation.
                assertThat(send("POST",path+"/advance","{\"expectedDataVersion\":2}",key()).statusCode()).isEqualTo(409);
                assertThat(jdbc.queryForObject("SELECT accounting_status FROM ai_extractions WHERE operation_id=?",String.class,operation)).isEqualTo("UNKNOWN");
                assertThat(jdbc.queryForObject("SELECT reserved_usd FROM ai_extractions WHERE operation_id=?",BigDecimal.class,operation)).isEqualByComparingTo("0.894912");
                reset(adapter); when(adapter.process(any())).thenAnswer(call -> new DemoFactDialogueAdapter().process(call.getArgument(0)));
                var next=advance(path,key());success(next);var saved=send("GET",path,null,null).body();
                release.countDown();success(first.get(5,TimeUnit.SECONDS));
                assertThat(send("GET",path,null,null).body()).isEqualTo(saved);
                var beforeReplay=advance(path,k);success(beforeReplay);assertThat(body(beforeReplay).path("operations")).hasSize(1);
                assertThat(send("PUT",app,FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion",1).put("industry","Changed").toString(),key()).statusCode()).isEqualTo(200);
                assertThat(body(send("GET",path,null,null)).path("state").asText()).isEqualTo("SUPERSEDED");
                assertThat(advance(path,k).body()).isEqualTo(beforeReplay.body());
            } finally {release.countDown();}
        }
    }
    @Test void fifthFailureExpiryAndRetryPreserveAnswerAndEvidence()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.CONFLICT_SOURCE);var r=advance(path,key());success(r);
        for(int i=1;i<=4;i++) {
            success(send("POST",path+"/answers",answer(body(r),i==3?DemoFactDialogueAdapter.THIRD_CONFLICT:"Не знаю."),key()));
            if(i<4) {r=advance(path,key());success(r);}
        }
        reset(adapter); when(adapter.process(any())).thenThrow(new ExtractionException(ExtractionException.Kind.PROVIDER,new ExtractionMetadata(null,"v1","v1",Duration.ZERO,2,null,null)));
        var failed=advance(path,key());success(failed);assertThat(body(failed).path("completedRounds").asInt()).isEqualTo(4);
        assertThat(body(failed).path("processedRounds").asInt()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_questions WHERE attempt_id=?",Integer.class,UUID.fromString(path.substring(path.lastIndexOf('/')+1)))).isEqualTo(4);assertThat(body(failed).path("state").asText()).isEqualTo("COLLECTING");
        var confirmationRequest=JSON.createObjectNode().put("expectedDataVersion",1).set("facts",body(failed).path("facts"));
        assertThat(send("POST",path+"/confirmations",confirmationRequest.toString(),key()).statusCode()).isEqualTo(409);        reset(adapter); when(adapter.process(any())).thenAnswer(call -> {
            UUID op=jdbc.queryForObject("SELECT operation_id FROM ai_extractions WHERE attempt_id=? AND status='RUNNING'",UUID.class,UUID.fromString(path.substring(path.lastIndexOf('/')+1)));
            expire(op);return new DemoFactDialogueAdapter().process(call.getArgument(0));
        });
        var expired=advance(path,key());success(expired);assertThat(body(expired).path("processedRounds").asInt()).isEqualTo(3);
        assertThat(body(expired).path("completedRounds").asInt()).isEqualTo(4);
        assertThat(send("POST",path+"/confirmations",confirmationRequest.toString(),key()).statusCode()).isEqualTo(409);
        reset(adapter); when(adapter.process(any())).thenAnswer(call -> {
            var d=new DemoFactDialogueAdapter().process(call.getArgument(0));
            // Inconsistent fact state (a description on an UNKNOWN fact); a question or readiness is no longer part of the V12 response.
            var f=d.result().facts();var inconsistent=new BusinessFacts.MonetaryFact(BusinessFacts.State.UNKNOWN,null,null,List.of(),"Inconsistent");
            return new FactDialogueResult(new FactModelResult(new BusinessFacts(inconsistent,f.operatingExpenses(),f.existingObligationPayments(),f.repaymentSource()),null,false),d.metadata());
        });
        var invalid=advance(path,key());success(invalid);
        var history=body(invalid).path("operations");assertThat(history.get(history.size()-1).path("error").path("code").asText()).isEqualTo("INVALID_RESPONSE");
        assertThat(body(invalid).path("processedRounds").asInt()).isEqualTo(3);
        reset(adapter); when(adapter.process(any())).thenAnswer(call -> new DemoFactDialogueAdapter().process(call.getArgument(0)));
        var retry=advance(path,key());success(retry);assertThat(body(retry).path("processedRounds").asInt()).isEqualTo(4);
        assertThat(body(retry).path("dialogue")).hasSize(4);assertThat(body(retry).path("state").asText()).isEqualTo("SUMMARY_READY");assertThat(body(retry).path("facts").path("monthlyRevenue").path("candidates")).hasSize(2);
        assertThat(body(retry).path("facts").path("repaymentSource").path("state").asText()).isEqualTo("KNOWN");
        assertThat(body(retry).path("facts").path("existingObligationPayments").path("state").asText()).isEqualTo("UNKNOWN");
        confirmationRequest=JSON.createObjectNode().put("expectedDataVersion",1).set("facts",body(retry).path("facts").deepCopy());
        ((com.fasterxml.jackson.databind.node.ObjectNode)confirmationRequest.path("facts").path("monthlyRevenue")).put("state","KNOWN").put("value",700000).put("period","MONTH").putNull("conflictDescription");
        clearInvocations(adapter);var confirmed=send("POST",path+"/confirmations",confirmationRequest.toString(),key());success(confirmed);verifyNoInteractions(adapter);
        assertThat(body(confirmed).path("facts").path("monthlyRevenue").path("value").asInt()).isEqualTo(700000);
    }
    /** TASK-027 criterion 5: concurrent advances of one accepted answer are serialized; no duplicate question or topic. */
    @Test void concurrentAdvancesSerializeAndNeverPublishDuplicateQuestionOrTopic()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.CONFLICT_SOURCE);var first=advance(path,key());success(first);
        success(send("POST",path+"/answers",answer(body(first),"Не знаю."),key()));
        UUID attemptId=UUID.fromString(path.substring(path.lastIndexOf('/')+1));
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        reset(adapter); when(adapter.process(any())).thenAnswer(call -> {
            calls.incrementAndGet();entered.countDown();
            // The winning call is held until every other request has returned, so the overlap is deterministic.
            if(!release.await(20,TimeUnit.SECONDS))throw new IllegalStateException("release not signalled");
            return new DemoFactDialogueAdapter().process(call.getArgument(0));});
        int n=6;var start=new CountDownLatch(1);var codes=new ArrayList<Integer>();
        try(var pool=Executors.newFixedThreadPool(n)) {
            var futures=new ArrayList<Future<HttpResponse<String>>>();
            try {
                for(int i=0;i<n;i++) {String k=key();futures.add(pool.submit(()->{start.await();return advance(path,k);}));}
                start.countDown();
                assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
                while(futures.stream().filter(Future::isDone).count()<n-1&&System.nanoTime()<deadline)Thread.sleep(10);
                assertThat(futures.stream().filter(Future::isDone).count()).isEqualTo(n-1);
            } finally {release.countDown();}
            for(var f:futures) codes.add(f.get(30,TimeUnit.SECONDS).statusCode());
        }
        // Losers are rejected or told the operation is active; none fails with a server error.
        assertThat(codes).allMatch(c->c==200||c==201||c==202||c==409).anyMatch(c->c==200||c==201);
        // The accepted answer was processed by exactly one operation, which published exactly one new question.
        assertThat(calls.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE attempt_id=? AND status='SUCCEEDED'",Integer.class,attemptId)).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT topic FROM fact_questions WHERE attempt_id=? ORDER BY round",String.class,attemptId))
            .containsExactly("OPERATING_EXPENSES","EXISTING_OBLIGATION_PAYMENTS");
        var after=body(send("GET",path,null,null));
        assertThat(after.path("processedRounds").asInt()).isEqualTo(1);assertThat(after.path("completedRounds").asInt()).isEqualTo(1);
        assertThat(after.path("state").asText()).isEqualTo("AWAITING_ANSWER");
    }
    @Test void sharedBudgetUnknownAndRejectedKeyReusable()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.COMPLETE);String k=key();
        jdbc.update("UPDATE ai_budget SET limit_usd=0.894911 WHERE id=1");
        var rejected=advance(path,k);assertThat(rejected.statusCode()).isEqualTo(409);assertThat(body(rejected).path("code").asText()).isEqualTo("AI_BUDGET_EXCEEDED");
        verifyNoInteractions(adapter);assertThat(body(send("GET",path,null,null)).path("operations")).isEmpty();
        jdbc.update("UPDATE ai_budget SET limit_usd=5 WHERE id=1");
        reset(adapter); when(adapter.process(any())).thenAnswer(call -> {
            // First send has known usage; the retry may have reached the provider but its outcome is unknown.
            StubSends.send(1,20L,30L);StubSends.started(2);
            var d=new DemoFactDialogueAdapter().process(call.getArgument(0));return new FactDialogueResult(d.result(),new ExtractionMetadata(OpenAiFactDialogueAdapter.MODEL,"v1","v1",Duration.ZERO,2,null,null));
        });
        var done=advance(path,k);success(done);var cost=body(done).path("operations").get(0).path("cost");
        assertThat(cost.path("accountingStatus").asText()).isEqualTo("UNKNOWN");assertThat(cost.path("reservedUsd").decimalValue()).isEqualByComparingTo("0.894912");
        var other=attempt(DemoFactDialogueAdapter.COMPLETE);jdbc.update("UPDATE ai_budget SET limit_usd=0.894912 WHERE id=1");
        assertThat(advance(other,key()).statusCode()).isEqualTo(409);
    }
    // ---- TASK-026 FIX-3: safe internal diagnostic. All inputs below are hand-written test data from a controlled
    // adapter; none is observed model output and none reproduces the old S12 failure, whose cause remains unknown.
    static final String PRIVATE="PRIVATE-MARKER-9c1d";
    ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> events;
    ch.qos.logback.classic.Logger diagnostics;
    @BeforeEach void captureDiagnostics() {
        diagnostics=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(com.nurlan.loanassistant.facts.FactAdvanceService.class);
        events=new ch.qos.logback.core.read.ListAppender<>();events.start();diagnostics.addAppender(events);
    }
    @AfterEach void releaseDiagnostics() {diagnostics.detachAppender(events);events.stop();}
    private List<String> diagnosticLines() {return events.list.stream().map(e->e.getFormattedMessage()+(e.getThrowableProxy()==null?"":" THROWABLE")).toList();}
    private static ExtractionMetadata settledMetadata() {return new ExtractionMetadata(OpenAiFactDialogueAdapter.MODEL,"v7","v2",Duration.ofMillis(5),1,2270L,263L);}
    private JsonNode lastOperation(HttpResponse<String> r)throws Exception {var ops=body(r).path("operations");return ops.get(ops.size()-1);}

    @Test void invalidDialogueResponseLogsOnlyTrustedOperationAndReasonSettlesAndReplaysSilently()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.INCOMPLETE);var first=advance(path,key());success(first);
        success(send("POST",path+"/answers",answer(body(first),DemoFactDialogueAdapter.ANSWER),key()));
        events.list.clear();
        // A fact violates the state rules and carries a private marker (a description on an UNKNOWN fact): rejected by the real validator path.
        reset(adapter);when(adapter.process(any())).thenAnswer(call -> {
            StubSends.send(1,2270L,263L);
            var d=new DemoFactDialogueAdapter().process(call.getArgument(0));
            var f=d.result().facts();
            var bad=new BusinessFacts.MonetaryFact(BusinessFacts.State.UNKNOWN,null,null,List.of(),PRIVATE);
            return new FactDialogueResult(new FactModelResult(new BusinessFacts(bad,f.operatingExpenses(),f.existingObligationPayments(),f.repaymentSource()),null,false),settledMetadata());
        });
        String k=key();var failed=advance(path,k);success(failed);
        var operation=lastOperation(failed);UUID id=UUID.fromString(operation.path("operationId").asText());
        assertThat(operation.path("status").asText()).isEqualTo("FAILED");assertThat(operation.path("error").path("code").asText()).isEqualTo("INVALID_RESPONSE");
        assertThat(jdbc.queryForObject("SELECT error_message FROM ai_extractions WHERE operation_id=?",String.class,id)).isEqualTo("Fact processing failed");
        assertThat(operation.path("cost").path("accountingStatus").asText()).isEqualTo("SETTLED");
        assertThat(operation.path("cost").path("estimatedUsd").decimalValue()).isEqualByComparingTo("0.002886");
        assertThat(operation.path("metadata").path("sends").asInt()).isEqualTo(1);
        // accepted answer preserved, rejected result not published, public JSON has no internal reason
        var attempt=body(failed);assertThat(attempt.path("completedRounds").asInt()).isEqualTo(1);assertThat(attempt.path("processedRounds").asInt()).isEqualTo(0);
        assertThat(attempt.path("state").asText()).isEqualTo("COLLECTING");assertThat(attempt.path("dialogue").get(0).path("answer").path("text").asText()).isEqualTo(DemoFactDialogueAdapter.ANSWER);
        assertThat(failed.body()).doesNotContain("FACT_STATE").doesNotContain("reason").doesNotContain(PRIVATE);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_questions WHERE operation_id=?",Integer.class,id)).isZero();
        // exactly one fixed event: constant name, server-generated operation id, allowlisted reason; no throwable
        assertThat(diagnosticLines()).containsExactly("fact_dialogue_invalid_response operation="+id+" reason=FACT_STATE");
        assertThat(events.list.get(0).getArgumentArray()).hasSize(2);
        // same-key replay: no adapter call, no second validation, no second event, identical body
        clearInvocations(adapter);var replay=advance(path,k);
        assertThat(replay.body()).isEqualTo(failed.body());verifyNoInteractions(adapter);assertThat(diagnosticLines()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE attempt_id=? AND error_code='INVALID_RESPONSE'",Integer.class,UUID.fromString(path.substring(path.lastIndexOf('/')+1)))).isEqualTo(1);
        // the rejected key leaves the attempt retryable and a valid retry still succeeds
        reset(adapter);when(adapter.process(any())).thenAnswer(call -> new DemoFactDialogueAdapter().process(call.getArgument(0)));
        var retry=advance(path,key());success(retry);assertThat(body(retry).path("processedRounds").asInt()).isEqualTo(1);assertThat(diagnosticLines()).hasSize(1);
    }
    /**
     * TASK-036: on V12 the provider response carries no question or readiness. Whatever a replacement adapter attaches to its
     * result (including what the pre-V12 dialogue rules rejected: SUFFICIENT_WITH_QUESTION, INSUFFICIENT_WITHOUT_QUESTION,
     * SUFFICIENT_WITH_CONFLICT) is ignored: the operation succeeds, the planner publishes its own fixed question or the summary,
     * nothing is logged and the private text never reaches the public response. The four codes themselves remain, for the
     * pre-V12 contract, in OpenAiFactDialogueAdapterTest and FactDialogueContractUpgradeTest.
     */
    @Test void modelQuestionAndReadinessAreIgnoredOnV12AndThePlannerDecides()throws Exception {
        // answers: accepted answers (through the default DEMO delegate) before the advance under test; the DEMO conflict source
        // yields a CONFLICT fact only after its third answer.
        record Case(String source,int answers,boolean sufficient,boolean question,String label) {}
        var topics=java.util.Arrays.stream(com.nurlan.loanassistant.facts.ClarificationPlanner.Topic.values()).map(t->t.text()).toList();
        for(var c:List.of(
            new Case(DemoFactDialogueAdapter.INCOMPLETE,0,true,true,"sufficient with a question"),
            new Case(DemoFactDialogueAdapter.INCOMPLETE,0,false,false,"insufficient without a question"),
            new Case(DemoFactDialogueAdapter.CONFLICT_SOURCE,3,true,false,"sufficient with a conflict"))) {
            var path=attempt(c.source());
            reset(adapter);when(adapter.process(any())).thenAnswer(call -> new DemoFactDialogueAdapter().process(call.getArgument(0)));
            if(c.answers()>0) {
                var r=advance(path,key());success(r);
                for(int i=1;i<=c.answers();i++) {
                    success(send("POST",path+"/answers",answer(body(r),i==3?DemoFactDialogueAdapter.THIRD_CONFLICT:"Не знаю."),key()));
                    if(i<c.answers()) {r=advance(path,key());success(r);}
                }
            }
            events.list.clear();
            reset(adapter);when(adapter.process(any())).thenAnswer(call -> {
                StubSends.send(1,2270L,263L);
                var d=new DemoFactDialogueAdapter().process(call.getArgument(0));
                return new FactDialogueResult(new FactModelResult(d.result().facts(),c.question()?new FactModelResult.Question(PRIVATE):null,c.sufficient()),settledMetadata());
            });
            var done=advance(path,key());success(done);
            var operation=lastOperation(done);
            assertThat(operation.path("status").asText()).as(c.label()).isEqualTo("SUCCEEDED");
            assertThat(done.body()).doesNotContain(PRIVATE);
            assertThat(diagnosticLines()).as(c.label()).isEmpty();
            var attempt=body(done);var dialogue=attempt.path("dialogue");
            if("AWAITING_ANSWER".equals(attempt.path("state").asText()))
                assertThat(topics).contains(dialogue.get(dialogue.size()-1).path("question").path("text").asText());
            else assertThat(attempt.path("state").asText()).isEqualTo("SUMMARY_READY");
            assertThat(operation.path("metadata").path("instructionVersion").asText()).isEqualTo("v7");
        }
    }
    @Test void trustedLinkFailureAndUnclassifiedInvalidResponseAreDistinguishedWithoutUnknownLeak()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.COMPLETE);
        reset(adapter);when(adapter.process(any())).thenAnswer(call -> {
            FactDialogueInput in=call.getArgument(0);StubSends.send(1,10L,10L);
            var d=new DemoFactDialogueAdapter().process(in);
            var wrong=new BusinessFacts.Candidate(BusinessFacts.Origin.SOURCE_TEXT,in.dataVersion(),UUID.randomUUID(),null,PRIVATE,new BigDecimal("900000"),BusinessFacts.Period.MONTH);
            var revenue=new BusinessFacts.MonetaryFact(BusinessFacts.State.KNOWN,new BigDecimal("900000"),BusinessFacts.Period.MONTH,List.of(wrong),null);
            var f=d.result().facts();
            return new FactDialogueResult(new FactModelResult(new BusinessFacts(revenue,f.operatingExpenses(),f.existingObligationPayments(),f.repaymentSource()),null,true),
                new ExtractionMetadata(OpenAiFactDialogueAdapter.MODEL,"v4","v1",Duration.ofMillis(1),1,10L,10L));
        });
        var link=advance(path,key());success(link);var id=UUID.fromString(lastOperation(link).path("operationId").asText());
        assertThat(lastOperation(link).path("error").path("code").asText()).isEqualTo("INVALID_RESPONSE");
        assertThat(lastOperation(link).path("cost").path("accountingStatus").asText()).isEqualTo("SETTLED");
        assertThat(diagnosticLines()).containsExactly("fact_dialogue_invalid_response operation="+id+" reason=TRUSTED_LINK");
        assertThat(link.body()).doesNotContain(PRIVATE);assertThat(body(link).path("processedRounds").asInt()).isZero();
        // Uninstrumented failure raised by the adapter keeps INVALID_RESPONSE, is UNCLASSIFIED, and the reserve stays UNKNOWN (no ledger row).
        events.list.clear();var second=attempt(DemoFactDialogueAdapter.COMPLETE);
        reset(adapter);when(adapter.process(any())).thenThrow(new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,new ExtractionMetadata(null,"v4","v1",Duration.ZERO,1,null,null)));
        var unclassified=advance(second,key());success(unclassified);var op=lastOperation(unclassified);
        assertThat(op.path("error").path("code").asText()).isEqualTo("INVALID_RESPONSE");
        assertThat(op.path("cost").path("accountingStatus").asText()).isEqualTo("UNKNOWN");assertThat(op.path("cost").path("reservedUsd").decimalValue()).isEqualByComparingTo("0.894912");
        assertThat(diagnosticLines()).containsExactly("fact_dialogue_invalid_response operation="+op.path("operationId").asText()+" reason=UNCLASSIFIED");
    }
    @Test void nonInvalidResponseFailuresEmitNoDiagnosticAndNeverLogPrivateText()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.COMPLETE);events.list.clear();
        reset(adapter);when(adapter.process(any())).thenThrow(new ExtractionException(ExtractionException.Kind.PROVIDER,new ExtractionMetadata(null,"v4","v1",Duration.ZERO,2,null,null)));
        var provider=advance(path,key());success(provider);assertThat(lastOperation(provider).path("error").path("code").asText()).isEqualTo("PROVIDER");
        reset(adapter);when(adapter.process(any())).thenThrow(new IllegalStateException(PRIVATE));
        var other=advance(path,key());success(other);assertThat(lastOperation(other).path("error").path("code").asText()).isEqualTo("CONFIGURATION");
        assertThat(events.list).isEmpty();assertThat(other.body()).doesNotContain(PRIVATE);
    }
    @Test void singleSendUsageSettlesAtPinnedRatesRoundedUp()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.COMPLETE);
        reset(adapter);when(adapter.process(any())).thenAnswer(call -> {
            StubSends.send(1,1L,1L);
            var d=new DemoFactDialogueAdapter().process(call.getArgument(0));
            return new FactDialogueResult(d.result(),new ExtractionMetadata(OpenAiFactDialogueAdapter.MODEL,"v1","v1",Duration.ofMillis(1),1,1L,1L));
        });
        var done=advance(path,key());success(done);var cost=body(done).path("operations").get(0).path("cost");
        assertThat(cost.path("accountingStatus").asText()).isEqualTo("SETTLED");
        assertThat(cost.path("estimatedUsd").decimalValue()).isEqualByComparingTo("0.000006");
        assertThat(cost.path("inputUsdPerMillion").decimalValue()).isEqualByComparingTo("0.75");
        assertThat(cost.path("outputUsdPerMillion").decimalValue()).isEqualByComparingTo("4.50");
    }
    @Test void twoSendsWithCompleteUsageSettleTheSumAndPersistPerSendRows()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.COMPLETE);
        reset(adapter);when(adapter.process(any())).thenAnswer(call -> {
            StubSends.send(1,1L,1L);StubSends.send(2,1L,1L);
            var d=new DemoFactDialogueAdapter().process(call.getArgument(0));
            return new FactDialogueResult(d.result(),new ExtractionMetadata(OpenAiFactDialogueAdapter.MODEL,"v1","v1",Duration.ofMillis(1),2,1L,1L));
        });
        var done=advance(path,key());success(done);var op=body(done).path("operations").get(0);
        assertThat(op.path("cost").path("accountingStatus").asText()).isEqualTo("SETTLED");
        assertThat(op.path("cost").path("estimatedUsd").decimalValue()).isEqualByComparingTo("0.000011");
        assertThat(op.path("metadata").path("sends").asInt()).isEqualTo(2);
        assertThat(op.path("metadata").path("inputTokens").asLong()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_provider_sends",Integer.class)).isGreaterThanOrEqualTo(2);
    }
    @Test void partialUsageOrAbsentLedgerKeepsFullReserveUnknown()throws Exception {
        var path=attempt(DemoFactDialogueAdapter.COMPLETE);
        reset(adapter);when(adapter.process(any())).thenAnswer(call -> {
            StubSends.send(1,5L,null); // partial usage
            var d=new DemoFactDialogueAdapter().process(call.getArgument(0));
            return new FactDialogueResult(d.result(),new ExtractionMetadata(OpenAiFactDialogueAdapter.MODEL,"v1","v1",Duration.ofMillis(1),1,5L,null));
        });
        var cost=body(advance(path,key())).path("operations").get(0).path("cost");
        assertThat(cost.path("accountingStatus").asText()).isEqualTo("UNKNOWN");
        assertThat(cost.path("reservedUsd").decimalValue()).isEqualByComparingTo("0.894912");
        assertThat(cost.path("estimatedUsd").isNull()).isTrue();
        // metadata that claims a send, usage and tokens but has no ledger row is never trusted
        var second=attempt(DemoFactDialogueAdapter.COMPLETE);
        reset(adapter);when(adapter.process(any())).thenAnswer(call -> {
            var d=new DemoFactDialogueAdapter().process(call.getArgument(0));
            return new FactDialogueResult(d.result(),new ExtractionMetadata(OpenAiFactDialogueAdapter.MODEL,"v1","v1",Duration.ofMillis(1),1,1L,1L));
        });
        assertThat(body(advance(second,key())).path("operations").get(0).path("cost").path("accountingStatus").asText()).isEqualTo("UNKNOWN");
    }
}
