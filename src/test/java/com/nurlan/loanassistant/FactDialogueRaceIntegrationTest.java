package com.nurlan.loanassistant;

import com.nurlan.loanassistant.ai.*;
import java.math.BigDecimal;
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
    @Override String expectedInstructionVersion(){return OpenAiFactDialogueAdapter.INSTRUCTION_VERSION;}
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
        var path=attempt(DemoFactDialogueAdapter.FIVE);var r=advance(path,key());success(r);
        for(int i=1;i<=5;i++) {
            success(send("POST",path+"/answers",answer(body(r),i==5?DemoFactDialogueAdapter.FIFTH:"Не знаю."),key()));
            if(i<5) {r=advance(path,key());success(r);}
        }
        reset(adapter); when(adapter.process(any())).thenThrow(new ExtractionException(ExtractionException.Kind.PROVIDER,new ExtractionMetadata(null,"v1","v1",Duration.ZERO,2,null,null)));
        var failed=advance(path,key());success(failed);assertThat(body(failed).path("completedRounds").asInt()).isEqualTo(5);
        assertThat(body(failed).path("processedRounds").asInt()).isEqualTo(4);assertThat(body(failed).path("state").asText()).isEqualTo("COLLECTING");
        var confirmationRequest=JSON.createObjectNode().put("expectedDataVersion",1).set("facts",body(failed).path("facts"));
        assertThat(send("POST",path+"/confirmations",confirmationRequest.toString(),key()).statusCode()).isEqualTo(409);        reset(adapter); when(adapter.process(any())).thenAnswer(call -> {
            UUID op=jdbc.queryForObject("SELECT operation_id FROM ai_extractions WHERE attempt_id=? AND status='RUNNING'",UUID.class,UUID.fromString(path.substring(path.lastIndexOf('/')+1)));
            expire(op);return new DemoFactDialogueAdapter().process(call.getArgument(0));
        });
        var expired=advance(path,key());success(expired);assertThat(body(expired).path("processedRounds").asInt()).isEqualTo(4);
        assertThat(body(expired).path("completedRounds").asInt()).isEqualTo(5);
        assertThat(send("POST",path+"/confirmations",confirmationRequest.toString(),key()).statusCode()).isEqualTo(409);
        reset(adapter); when(adapter.process(any())).thenAnswer(call -> {
            var d=new DemoFactDialogueAdapter().process(call.getArgument(0));
            return new FactDialogueResult(new FactModelResult(d.result().facts(),new FactModelResult.Question("Sixth?"),false),d.metadata());
        });
        var invalid=advance(path,key());success(invalid);
        var history=body(invalid).path("operations");assertThat(history.get(history.size()-1).path("error").path("code").asText()).isEqualTo("INVALID_RESPONSE");
        assertThat(body(invalid).path("processedRounds").asInt()).isEqualTo(4);
        reset(adapter); when(adapter.process(any())).thenAnswer(call -> new DemoFactDialogueAdapter().process(call.getArgument(0)));
        var retry=advance(path,key());success(retry);assertThat(body(retry).path("processedRounds").asInt()).isEqualTo(5);
        assertThat(body(retry).path("dialogue")).hasSize(5);assertThat(body(retry).path("facts").path("monthlyRevenue").path("candidates")).hasSize(2);
        confirmationRequest=JSON.createObjectNode().put("expectedDataVersion",1).set("facts",body(retry).path("facts").deepCopy());
        ((com.fasterxml.jackson.databind.node.ObjectNode)confirmationRequest.path("facts").path("monthlyRevenue")).put("state","KNOWN").put("value",700000).put("period","MONTH").putNull("conflictDescription");
        clearInvocations(adapter);var confirmed=send("POST",path+"/confirmations",confirmationRequest.toString(),key());success(confirmed);verifyNoInteractions(adapter);
        assertThat(body(confirmed).path("facts").path("monthlyRevenue").path("value").asInt()).isEqualTo(700000);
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
