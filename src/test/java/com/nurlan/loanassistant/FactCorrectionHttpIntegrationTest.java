package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.nurlan.loanassistant.ai.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Real HTTP/PG, application locks and a gated provider; no paid calls. */
@org.springframework.boot.test.context.SpringBootTest(webEnvironment=org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties={"loan.ai.mode=REAL","loan.ai.api-key=fictional-analysis-test","loan.correction.test=true"})
class FactCorrectionHttpIntegrationTest extends AnalysisHttpIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired com.nurlan.loanassistant.facts.FactCorrectionService corrections;
    @org.springframework.beans.factory.annotation.Autowired com.nurlan.loanassistant.manager.ManagerReviewService managers;
    @org.springframework.beans.factory.annotation.Autowired com.nurlan.loanassistant.application.ApplicationService applications;
    final ObjectMapper exact=new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    @Override JsonNode body(java.net.http.HttpResponse<String> r)throws Exception{return exact.readTree(r.body());}
    static final List<ObjectNode> CORRECTIONS=new CopyOnWriteArrayList<>();
    @Override java.net.http.HttpResponse<String> send(String method,String path,String body,String key)throws Exception {
        var r=super.send(method,path,body,key);FactAttemptHttpIntegrationTest.capture(CORRECTIONS,method,path,r);return r;
    }
    @AfterAll static void correctionCaptures()throws Exception {JSON.writerWithDefaultPrettyPrinter().writeValue(java.nio.file.Path.of("target/http-fact-correction-samples.json").toFile(),CORRECTIONS);}
    ObjectNode correction(Confirmed c,String value)throws Exception {
        var saved=body(send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null));
        ObjectNode facts=saved.path("facts").deepCopy();((ObjectNode)facts.path("monthlyRevenue")).put("value",new BigDecimal(value));
        return JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts);
    }
    String path(Confirmed c){return c.attempt()+"/confirmations/"+c.confirmation()+"/corrections";}
    UUID uuid(String p){return UUID.fromString(p.substring(p.lastIndexOf('/')+1));}
    String review(Confirmed c,JsonNode analysis){return "/api/manager/applications/"+uuid(c.app())+"/reviews/"+analysis.path("operationId").asText();}
    @Test void chainNoOpScopeExactReplayAfterPutAndIndependentRoot()throws Exception {
        var c=confirmed();String old=send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null).body();
        String beforeAttempt=send("GET",c.attempt(),null,null).body();var budget=jdbc.queryForList("SELECT * FROM ai_budget");
        var a=send("POST",c.app()+"/analyses",request(c),key());var review=review(c,body(a));
        String takeKey=key(),takeRequest="{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\"}";
        var take=send("POST",review+"/take",takeRequest,takeKey);assertThat(take.statusCode()).isEqualTo(201);
        String k=key();var noop=correction(c,"700000.00");code(send("POST",path(c),noop.toString(),k),409,"NO_FACT_CHANGES");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE application_id=? AND idempotency_key=? AND supersedes_confirmation_id IS NOT NULL",Integer.class,uuid(c.app()),UUID.fromString(k))).isZero();
        var request=correction(c,"9007199254740993.27");
        var preview=send("POST",path(c)+"/preview",request.toString(),null);assertThat(preview.statusCode()).isEqualTo(200);
        assertThat(body(preview).path("analysisCapability").path("supported").asBoolean()).isTrue();
        var r=send("POST",path(c),request.toString(),k);assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        assertThat(body(r).path("supersedesConfirmationId").asText()).isEqualTo(c.confirmation());
        assertThat(new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(r.body()).path("facts").path("monthlyRevenue").path("value").decimalValue()).isEqualByComparingTo("9007199254740993.27");
        assertThat(send("GET",c.attempt(),null,null).body()).isEqualTo(beforeAttempt);
        assertThat(send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null).body()).isEqualTo(old);
        code(send("POST",path(c),request.toString(),key()),409,"CONFIRMATION_SUPERSEDED");
        code(send("POST",c.app()+"/analyses",request(c),key()),409,"CONFIRMATION_SUPERSEDED");
        code(send("POST",review+"/close","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"IN_PROGRESS\",\"comment\":\"done\"}",key()),409,"CONFIRMATION_SUPERSEDED");
        assertThat(send("POST",review+"/take",takeRequest,takeKey).body()).isEqualTo(take.body());
        assertThat(send("POST",c.app()+"/analyses",request(c),a.headers().firstValue("Idempotency-Key").orElse(key())).statusCode()).isEqualTo(409);
        var next=new Confirmed(c.app(),body(r).path("confirmationId").asText(),c.attempt());
        var q=correction(next,"800000");String k2=key();var r2=send("POST",path(next),q.toString(),k2);assertThat(r2.statusCode()).as(r2.body()).isEqualTo(201);
        var context=body(send("GET",c.attempt()+"/confirmations",null,null));assertThat(context.path("rootConfirmationId").asText()).isEqualTo(c.confirmation());
        assertThat(context.path("currentConfirmationId")).isEqualTo(body(r2).path("confirmationId"));assertThat(context.path("nodes")).hasSize(3);
        var detail=body(send("GET",review,null,null));assertThat(detail.path("eligibility").path("confirmationSuperseded").asBoolean()).isTrue();
        assertThat(detail.path("reviewStatus").asText()).isEqualTo("IN_PROGRESS");assertThat(detail.path("eligibility").path("linkedSuccessfulReviews")).hasSize(1);
        var all=body(send("GET","/api/manager/reviews?scope=current",null,null));assertThat(all.findValuesAsText("analysisOperationId")).contains(body(a).path("operationId").asText());
        var active=body(send("GET","/api/manager/reviews?scope=current&confirmationScope=active",null,null));assertThat(active.findValuesAsText("analysisOperationId")).doesNotContain(body(a).path("operationId").asText());
        code(send("POST",path(next),q.toString(),k),409,"IDEMPOTENCY_KEY_CONFLICT");
        var invalid=request.deepCopy();((ObjectNode)invalid.path("facts").path("monthlyRevenue").path("candidates").get(0)).put("submittedValue",99);
        code(send("POST",path(c),invalid.toString(),k),400,"VALIDATION_FAILED");
        var edit=FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion",1).put("industry","Updated");assertThat(send("PUT",c.app(),edit.toString(),key()).statusCode()).isEqualTo(200);
        assertThat(send("POST",path(c),request.toString(),k).body()).isEqualTo(r.body());
        assertThat(send("POST",path(next),q.toString(),k2).headers().firstValue("location")).isEqualTo(r2.headers().firstValue("location"));
        var primary=jdbc.queryForMap("SELECT normalized_request,idempotency_key FROM fact_confirmations WHERE confirmation_id=?",UUID.fromString(c.confirmation()));
        assertThat(send("POST",c.attempt()+"/confirmations",(String)primary.get("normalized_request"),primary.get("idempotency_key").toString()).body()).isEqualTo(old);
        code(send("POST",c.attempt()+"/confirmations/"+UUID.randomUUID()+"/corrections",request.toString(),k),409,"IDEMPOTENCY_KEY_CONFLICT");
        assertThat(jdbc.queryForList("SELECT * FROM ai_budget")).isEqualTo(budget);
    }
    @Test void concurrentCorrectionKeysHaveOneSuccessorOrExactReplay()throws Exception {
        for(boolean same:List.of(false,true)) {
            var c=confirmed();String raw=correction(c,"800000").toString(),k=key();var gate=new CountDownLatch(1);
            try(var pool=Executors.newFixedThreadPool(2)) {
                var a=pool.submit(()->{gate.await();return send("POST",path(c),raw,k);});
                var b=pool.submit(()->{gate.await();return send("POST",path(c),raw,same?k:key());});gate.countDown();var one=a.get(10,TimeUnit.SECONDS);var two=b.get(10,TimeUnit.SECONDS);
                if(same){assertThat(one.statusCode()).isEqualTo(201);assertThat(two.body()).isEqualTo(one.body());}else assertThat(List.of(one.statusCode(),two.statusCode())).containsExactlyInAnyOrder(201,409);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE supersedes_confirmation_id=?",Integer.class,UUID.fromString(c.confirmation()))).isEqualTo(1);
            }
        }
    }
    @Test void strictCorrectionValidationAndAdvisoryBudgetRead()throws Exception {
        var c=confirmed();var q=correction(c,"800000");String k=key();
        code(send("POST",path(c),q.toString(),null),400,"INVALID_REQUEST");
        code(send("POST",path(c),q.toString(),"bad-key"),400,"INVALID_REQUEST");
        code(send("POST",path(c),"{}",k),400,"INVALID_REQUEST");
        var noChanges=body(send("POST",path(c)+"/preview",correction(c,"700000.00").toString(),null));assertThat(noChanges.path("hasChanges").asBoolean()).isFalse();
        var r=send("POST",path(c),q.toString(),k);assertThat(r.statusCode()).isEqualTo(201);
        var invalid=q.deepCopy().put("expectedDataVersion",0);code(send("POST",path(c),invalid.toString(),k),400,"VALIDATION_FAILED");
        invalid.put("expectedDataVersion","1");code(send("POST",path(c),invalid.toString(),k),400,"INVALID_REQUEST");
        var current=new Confirmed(c.app(),body(r).path("confirmationId").asText(),c.attempt());
        jdbc.update("UPDATE ai_budget SET limit_usd=0 WHERE id=1");
        try {
            var context=body(send("GET",c.attempt()+"/confirmations",null,null));assertThat(context.path("nodes").get(1).path("analysisLaunch").path("reasons").toString()).contains("AI_BUDGET_EXCEEDED");
            assertThat(body(send("POST",path(current)+"/preview",correction(current,"800001").toString(),null)).path("analysisCapability").path("supported").asBoolean()).isTrue();
            assertThat(jdbc.queryForObject("SELECT limit_usd FROM ai_budget WHERE id=1",BigDecimal.class)).isEqualByComparingTo("0");
        }finally{jdbc.update("UPDATE ai_budget SET limit_usd=100 WHERE id=1");}
        code(send("GET",c.app()+"/fact-attempts/"+UUID.randomUUID()+"/confirmations",null,null),404,"FACT_ATTEMPT_NOT_FOUND");
        code(send("POST",c.attempt()+"/confirmations/"+UUID.randomUUID()+"/corrections",q.toString(),key()),404,"FACT_CONFIRMATION_NOT_FOUND");
    }
    @Test void correctionDuringProviderPreservesInputBudgetMutexAndLateHistory()throws Exception {
        var c=confirmed();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);String k=key();
        when(adapter.analyze(any())).thenAnswer(a->{var in=(AnalysisInput)a.getArgument(0);assertThat(in.confirmation().confirmationId().toString()).isEqualTo(c.confirmation());
            entered.countDown();assertThat(release.await(20,TimeUnit.SECONDS)).isTrue();return new AnalysisResult(report(),usage(1,100L,200L));});
        try(var pool=Executors.newSingleThreadExecutor()) {
            var future=pool.submit(()->send("POST",c.app()+"/analyses",request(c),k));assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
            var before=jdbc.queryForList("SELECT * FROM ai_extractions WHERE application_id=? AND status='RUNNING'",uuid(c.app()));
            assertThat(send("POST",path(c)+"/preview",correction(c,"800000").toString(),null).statusCode()).isEqualTo(200);
            assertThat(jdbc.queryForList("SELECT * FROM ai_extractions WHERE application_id=? AND status='RUNNING'",uuid(c.app()))).isEqualTo(before);
            var r=send("POST",path(c),correction(c,"800000").toString(),key());assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
            assertThat(jdbc.queryForList("SELECT * FROM ai_extractions WHERE application_id=? AND status='RUNNING'",uuid(c.app()))).isEqualTo(before);
            var next=new Confirmed(c.app(),body(r).path("confirmationId").asText(),c.attempt());
            code(send("POST",c.app()+"/analyses",request(next),key()),409,"OPERATION_IN_PROGRESS");
            assertThat(body(send("GET",c.attempt()+"/confirmations",null,null)).path("nodes").get(1).path("analysisLaunch").path("reasons").toString()).contains("OPERATION_IN_PROGRESS");
            release.countDown();var late=future.get(10,TimeUnit.SECONDS);assertThat(body(late).path("status").asText()).isEqualTo("SUCCEEDED");
            assertThat(send("POST",c.app()+"/analyses",request(c),k).body()).isEqualTo(late.body());
            code(send("POST",review(c,body(late))+"/take","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\"}",key()),409,"CONFIRMATION_SUPERSEDED");
            reset(adapter);when(adapter.analyze(any())).thenReturn(new AnalysisResult(report(),usage(0,null,null)));
            assertThat(body(send("POST",c.app()+"/analyses",request(next),key())).path("status").asText()).isEqualTo("SUCCEEDED");
            assertThat(body(send("GET",review(c,body(late)),null,null)).path("eligibility").path("linkedSuccessfulReviews")).hasSize(2);
        }finally{release.countDown();}
    }
    @Test void independentAttemptAndApplicationWideCorrectionKey()throws Exception {
        var c=confirmed();String k=key();var q=correction(c,"800000");assertThat(send("POST",path(c),q.toString(),k).statusCode()).isEqualTo(201);
        var t=send("POST",c.app()+"/fact-attempts","{\"dataVersion\":1}",key());String p=t.headers().firstValue("location").orElseThrow();
        var summary=body(send("POST",p+"/advance","{\"expectedDataVersion\":1}",key()));
        var initial=JSON.createObjectNode().put("expectedDataVersion",1).set("facts",summary.path("facts"));
        var root=body(send("POST",p+"/confirmations",initial.toString(),key()));var independent=new Confirmed(c.app(),root.path("confirmationId").asText(),p);
        var q2=correction(independent,"800000");code(send("POST",path(independent),q2.toString(),k),409,"IDEMPOTENCY_KEY_CONFLICT");
        assertThat(body(send("POST",c.app()+"/analyses",request(independent),key())).path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(body(send("GET",p+"/confirmations",null,null)).path("nodes")).hasSize(1);
        assertThat(send("POST",path(independent),q2.toString(),key()).statusCode()).isEqualTo(201);
    }
    private void waitForApplicationLock() {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);boolean waiting=false;
        while(System.nanoTime()<end) {
            if(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock' AND query LIKE '%application_drafts%'",Integer.class)>0){waiting=true;break;}
            Thread.onSpinWait();
        }
        assertThat(waiting).as("contender waits on shared application lock").isTrue();
    }
    @Test void bothCommitOrdersAgainstTakeClosePutAndNewReservation()throws Exception {
        for(String action:List.of("TAKE","CLOSE","PUT","ANALYSIS"))for(boolean correctionFirst:List.of(false,true)) {
            if(action.equals("ANALYSIS")&&!correctionFirst)continue; // in-flight reservation-first case above
            var c=confirmed();var q=correction(c,"800000");JsonNode analysis=action.equals("TAKE")||action.equals("CLOSE")?body(send("POST",c.app()+"/analyses",request(c),key())):null;
            var held=new CountDownLatch(1);var release=new CountDownLatch(1);String k=key();
            var edit=FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion",1).put("industry","Updated");
            try(var pool=Executors.newFixedThreadPool(2)) {
                var first=pool.submit(()->tx.execute(t->{
                    if(correctionFirst)corrections.correct(uuid(c.app()),uuid(c.attempt()),UUID.fromString(c.confirmation()),UUID.fromString(k),q);
                    else if(action.equals("PUT"))applications.update(uuid(c.app()),UUID.randomUUID(),exact.convertValue(edit,com.nurlan.loanassistant.application.UpdateApplicationRequest.class));
                    else managers.act(uuid(c.app()),UUID.fromString(analysis.path("operationId").asText()),UUID.randomUUID(),action,new com.nurlan.loanassistant.manager.ManagerReview.Command(1,"NEW",action.equals("CLOSE")?"done":null));
                    held.countDown();try{assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();}catch(InterruptedException e){throw new RuntimeException(e);}return true;
                }));
                assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                var second=pool.submit(()->!correctionFirst?send("POST",path(c),q.toString(),k):action.equals("PUT")?send("PUT",c.app(),edit.toString(),key()):action.equals("ANALYSIS")?send("POST",c.app()+"/analyses",request(c),key()):
                    send("POST",review(c,analysis)+"/"+action.toLowerCase(Locale.ROOT),"{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\",\"comment\":\"done\"}",key()));
                try{waitForApplicationLock();}finally{release.countDown();}
                assertThat(first.get(10,TimeUnit.SECONDS)).isTrue();var result=second.get(10,TimeUnit.SECONDS);
                if(correctionFirst&&!action.equals("PUT"))code(result,409,"CONFIRMATION_SUPERSEDED");
                else if(!correctionFirst&&action.equals("PUT"))code(result,409,"DATA_VERSION_CONFLICT");
                else assertThat(result.statusCode()).as(result.body()).isEqualTo(action.equals("PUT")?200:201);
                if(analysis!=null&&!correctionFirst)assertThat(body(send("GET",review(c,analysis),null,null)).path("reviewStatus").asText()).isEqualTo(action.equals("TAKE")?"IN_PROGRESS":"CLOSED");
            }finally{release.countDown();}
        }
    }
    private void cloneCorrection(Confirmed source,UUID id,UUID parent,UUID app,UUID attempt,int version) {
        jdbc.update("""
            INSERT INTO fact_confirmations(confirmation_id,application_id,attempt_id,data_version,processed_rounds,operation_id,confirmed_at,
              actor,changed_facts,normalized_request,facts,idempotency_key,response_location,response_body,supersedes_confirmation_id)
            SELECT ?,?,?,?,processed_rounds,operation_id,clock_timestamp(),actor,'["monthlyRevenue"]'::jsonb,'direct SQL',
              jsonb_set(facts,'{monthlyRevenue,value}','800001'),?,response_location,
              jsonb_set(response_body::jsonb,'{supersedesConfirmationId}',to_jsonb(?::text))::text,?
            FROM fact_confirmations WHERE confirmation_id=?
            """,id,app,attempt,version,UUID.randomUUID(),parent,parent,UUID.fromString(source.confirmation()));
    }
    @Test void directSqlCannotForkCycleCrossBindOrActOrReserveOnAncestor()throws Exception {
        var c=confirmed();var other=confirmed();UUID app=uuid(c.app()),attempt=uuid(c.attempt()),root=UUID.fromString(c.confirmation());
        assertThatThrownBy(()->cloneCorrection(c,UUID.randomUUID(),UUID.randomUUID(),app,attempt,1)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(()->cloneCorrection(c,UUID.randomUUID(),root,uuid(other.app()),uuid(other.attempt()),1)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(()->cloneCorrection(c,root,root,app,attempt,1)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO fact_confirmations(confirmation_id,application_id,attempt_id,data_version,processed_rounds,operation_id,confirmed_at,
              actor,changed_facts,normalized_request,facts,idempotency_key,response_location,response_body)
            SELECT ?,application_id,attempt_id,data_version,processed_rounds,operation_id,confirmed_at,actor,changed_facts,normalized_request,
              facts,?,response_location,response_body FROM fact_confirmations WHERE confirmation_id=?
            """,UUID.randomUUID(),UUID.randomUUID(),root)).isInstanceOf(DataAccessException.class).hasStackTraceContaining("fact_confirmation_root");
        var analysis=body(send("POST",c.app()+"/analyses",request(c),key()));
        var result=send("POST",path(c),correction(c,"800000").toString(),key());assertThat(result.statusCode()).isEqualTo(201);
        assertThatThrownBy(()->cloneCorrection(c,UUID.randomUUID(),root,app,attempt,1)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE fact_confirmations SET supersedes_confirmation_id=? WHERE confirmation_id=?",UUID.fromString(body(result).path("confirmationId").asText()),root)).isInstanceOf(DataAccessException.class);
        UUID op=UUID.fromString(analysis.path("operationId").asText());
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO manager_actions(action_id,application_id,analysis_operation_id,data_version,confirmation_id,product_version,action,from_status,to_status)
            VALUES(?,?,?,1,?,?,'TAKE','NEW','IN_PROGRESS')
            """,UUID.randomUUID(),app,op,root,active.productVersion())).isInstanceOf(DataAccessException.class).hasStackTraceContaining("superseded manager");
        for(String product:List.of(active.productVersion(),"correction-other-v1")) {
            if(!product.equals(active.productVersion()))registry.register(new com.nurlan.loanassistant.credit.LoanTerms(product,active.calculationVersion(),active.currency(),active.annualRatePercent(),active.repaymentType(),active.paymentFrequency(),active.minAmount(),active.maxAmount(),active.minTermMonths(),active.maxTermMonths()));
            assertThatThrownBy(()->jdbc.update("""
                INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,purpose,confirmation_id,product_version,repayment_plan,mode,status,accounting_status)
                SELECT ?,application_id,data_version,?,'CREDIT_ANALYSIS',confirmation_id,?,repayment_plan,'DEMO','RUNNING','NOT_APPLICABLE' FROM ai_extractions WHERE operation_id=?
                """,UUID.randomUUID(),UUID.randomUUID(),product,op)).isInstanceOf(DataAccessException.class).hasStackTraceContaining("Cannot reserve analysis");
        }
    }
    @Test void expiredRunningPreviewAndCorrectionDoNotRecoverOrSettleBudget()throws Exception {
        var c=confirmed();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(adapter.analyze(any())).thenAnswer(a->{entered.countDown();assertThat(release.await(20,TimeUnit.SECONDS)).isTrue();return new AnalysisResult(report(),usage(1,100L,200L));});
        try(var pool=Executors.newSingleThreadExecutor()) {
            var future=pool.submit(()->send("POST",c.app()+"/analyses",request(c),key()));assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
            tx.executeWithoutResult(t->{jdbc.execute("ALTER TABLE ai_extractions DISABLE TRIGGER guard_ai_operation_history");jdbc.update("UPDATE ai_extractions SET created_at=clock_timestamp()-interval '61 seconds' WHERE application_id=? AND status='RUNNING'",uuid(c.app()));jdbc.execute("ALTER TABLE ai_extractions ENABLE TRIGGER guard_ai_operation_history");});
            var before=jdbc.queryForList("SELECT * FROM ai_extractions WHERE application_id=?",uuid(c.app()));var budget=jdbc.queryForList("SELECT * FROM ai_budget");String raw=correction(c,"800000").toString();
            assertThat(send("POST",path(c)+"/preview",raw,null).statusCode()).isEqualTo(200);assertThat(send("POST",path(c),raw,key()).statusCode()).isEqualTo(201);
            assertThat(jdbc.queryForList("SELECT * FROM ai_extractions WHERE application_id=?",uuid(c.app()))).isEqualTo(before);assertThat(jdbc.queryForList("SELECT * FROM ai_budget")).isEqualTo(budget);
            assertThat(body(send("GET",c.app(),null,null)).path("aiStatus").asText()).isEqualTo("RUNNING");
            release.countDown();var late=body(future.get(10,TimeUnit.SECONDS));assertThat(late.path("error").path("code").asText()).isEqualTo("PROCESSING_INTERRUPTED");assertThat(late.path("cost").path("accountingStatus").asText()).isEqualTo("UNKNOWN");
        }finally{release.countDown();}
    }
}
