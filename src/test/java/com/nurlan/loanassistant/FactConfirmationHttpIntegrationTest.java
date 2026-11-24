package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.nurlan.loanassistant.ai.DemoFactDialogueAdapter;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessException;
import static org.assertj.core.api.Assertions.*;

@org.springframework.boot.test.context.SpringBootTest(webEnvironment=org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties={"loan.ai.mode=DEMO","loan.confirmation.test=true"})
class FactConfirmationHttpIntegrationTest extends FactDialogueHttpIntegrationTest {
    @org.springframework.beans.factory.annotation.Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @org.springframework.beans.factory.annotation.Autowired com.nurlan.loanassistant.facts.FactConfirmationService confirmations;
    @org.springframework.beans.factory.annotation.Autowired com.nurlan.loanassistant.application.ApplicationService applications;
    @org.springframework.beans.factory.annotation.Autowired ObjectMapper mapper;
    @AfterAll static void confirmationCaptures() throws Exception {
        JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-fact-confirmation-samples.json").toFile(),SAMPLES);
    }
    ObjectNode request(JsonNode summary) {return JSON.createObjectNode().put("expectedDataVersion",1).set("facts",summary.path("facts").deepCopy());}
    String app(String p){return p.substring(0,p.indexOf("/fact-attempts"));}
    UUID id(String p){return UUID.fromString(p.substring(p.lastIndexOf('/')+1));}
    JsonNode ready(String p)throws Exception {var r=advance(p,key());success(r);return body(r);}
    void code(java.net.http.HttpResponse<String> r,int status,String code)throws Exception {assertThat(r.statusCode()).as(r.body()).isEqualTo(status);assertThat(body(r).path("code").asText()).isEqualTo(code);}
    @Test void unchangedSnapshotReplayDiscoveryBudgetAndHistory()throws Exception {
        String p=attempt(DemoFactDialogueAdapter.COMPLETE),k=key();JsonNode proposal=ready(p);String raw=request(proposal).toString();
        var draft=send("GET",app(p),null,null).body();var budget=jdbc.queryForList("SELECT * FROM ai_budget");var ops=jdbc.queryForList("SELECT * FROM ai_extractions WHERE attempt_id=?",id(p));
        var r=send("POST",p+"/confirmations",raw,k);success(r);String location=r.headers().firstValue("location").orElseThrow();
        assertThat(send("GET",location,null,null).body()).isEqualTo(r.body());assertThat(body(r).path("facts")).isEqualTo(proposal.path("facts"));
        var current=body(send("GET",p,null,null));assertThat(current.path("state").asText()).isEqualTo("CONFIRMED");assertThat(current.path("confirmationId")).isEqualTo(body(r).path("confirmationId"));
        assertThat(current.path("facts")).isEqualTo(proposal.path("facts"));assertThat(body(send("GET",app(p)+"/fact-attempts",null,null)).get(0).path("confirmationId")).isEqualTo(current.path("confirmationId"));
        assertThat(send("GET",app(p),null,null).body()).isEqualTo(draft);assertThat(jdbc.queryForList("SELECT * FROM ai_budget")).isEqualTo(budget);assertThat(jdbc.queryForList("SELECT * FROM ai_extractions WHERE attempt_id=?",id(p))).isEqualTo(ops);
        assertThat(jdbc.queryForObject("SELECT changed_facts::text FROM fact_confirmations WHERE attempt_id=?",String.class,id(p))).isEqualTo("[]");
        assertThat(send("POST",p+"/confirmations",raw,k).body()).isEqualTo(r.body());code(send("POST",p+"/confirmations",raw,key()),409,"DIALOG_STATE_CONFLICT");
        var changed=FactAttemptHttpIntegrationTest.draft().put("businessDescription",DemoFactDialogueAdapter.COMPLETE).put("expectedDataVersion",1).put("industry","Updated");
        assertThat(send("PUT",app(p),changed.toString(),key()).statusCode()).isEqualTo(200);
        assertThat(send("POST",p+"/confirmations",raw,k).body()).isEqualTo(r.body());assertThat(send("GET",location,null,null).body()).isEqualTo(r.body());
        String other=attempt(DemoFactDialogueAdapter.COMPLETE);code(send("GET",other+"/confirmations/"+body(r).path("confirmationId").asText(),null,null),404,"FACT_CONFIRMATION_NOT_FOUND");
        for(String sql:List.of("UPDATE fact_confirmations SET actor='changed' WHERE attempt_id=?","DELETE FROM fact_confirmations WHERE attempt_id=?","UPDATE fact_attempts SET state='SUPERSEDED' WHERE attempt_id=?","UPDATE fact_attempts SET facts='{}'::jsonb WHERE attempt_id=?"))assertThatThrownBy(()->jdbc.update(sql,id(p))).isInstanceOf(DataAccessException.class);
    }
    @Test void correctionsReferencesScaleAndInvalidBeforeReplay()throws Exception {
        String p=attempt(DemoFactDialogueAdapter.COMPLETE),k=key();var q=request(ready(p));ObjectNode revenue=(ObjectNode)q.path("facts").path("monthlyRevenue");revenue.put("value",750000);
        var r=send("POST",p+"/confirmations",q.toString(),k);success(r);JsonNode refs=body(r).path("facts").path("monthlyRevenue").path("candidates");assertThat(refs).hasSize(1);assertThat(refs.get(0).path("origin").asText()).isEqualTo("USER_EDIT");assertThat(refs.get(0).path("quote").isNull()).isTrue();
        assertThat(body(send("GET",p,null,null)).path("facts").path("monthlyRevenue").path("value").asInt()).isEqualTo(900000);
        var metadata=jdbc.queryForMap("SELECT actor,changed_facts::text,confirmed_at FROM fact_confirmations WHERE attempt_id=?",id(p));assertThat(metadata.get("actor")).isEqualTo("ENTREPRENEUR_DEMO");assertThat(metadata.get("changed_facts")).isEqualTo("[\"monthlyRevenue\"]");
        revenue.put("value",new java.math.BigDecimal("750000.00"));assertThat(send("POST",p+"/confirmations",q.toString(),k).body()).isEqualTo(r.body());
        revenue.put("value",750001);code(send("POST",p+"/confirmations",q.toString(),k),409,"IDEMPOTENCY_KEY_CONFLICT");
        ((ObjectNode)revenue.path("candidates").get(0)).put("submittedValue",1);code(send("POST",p+"/confirmations",q.toString(),k),400,"VALIDATION_FAILED");
        ((ObjectNode)revenue.path("candidates").get(0)).put("origin","USER_EDIT");code(send("POST",p+"/confirmations",q.toString(),k),400,"VALIDATION_FAILED");
    }
    @Test void fifthCorrectionAndUnresolvedConflict()throws Exception {
        for(boolean resolve:List.of(false,true)) {
            String p=attempt(DemoFactDialogueAdapter.CONFLICT_SOURCE);var r=advance(p,key());
            for(int i=1;i<=4;i++){success(send("POST",p+"/answers",answer(body(r),i==3?DemoFactDialogueAdapter.THIRD_CONFLICT:"Не знаю."),key()));if(i==4)code(send("POST",p+"/confirmations",request(body(r)).toString(),key()),409,"DIALOG_STATE_CONFLICT");r=advance(p,key());success(r);}
            var q=request(body(r));ObjectNode revenue=(ObjectNode)q.path("facts").path("monthlyRevenue");
            if(resolve)revenue.put("state","KNOWN").put("value",700000).put("period","MONTH").putNull("conflictDescription");
            var saved=send("POST",p+"/confirmations",q.toString(),key());success(saved);
            JsonNode confirmed=body(saved).path("facts").path("monthlyRevenue");assertThat(confirmed.path("candidates")).hasSize(2);
            assertThat(confirmed.path("state").asText()).isEqualTo(resolve?"KNOWN":"CONFLICT");assertThat(body(saved).path("processedRounds").asInt()).isEqualTo(4);
            JsonNode history=body(send("GET",p,null,null));assertThat(history.path("facts").path("monthlyRevenue").path("candidates")).hasSize(2);assertThat(history.path("dialogue")).hasSize(4);
        }
    }
    @Test void strictRequestsReadinessNoOpPutAndVersionOrder()throws Exception {
        String p=attempt(DemoFactDialogueAdapter.COMPLETE),k=key();var q=request(ready(p));
        for(String raw:List.of("{}",q.toString().replace("\"expectedDataVersion\":1","\"expectedDataVersion\":\"1\""),q.toString().replace("\"expectedDataVersion\":1","\"expectedDataVersion\":1,\"expectedDataVersion\":1")))code(send("POST",p+"/confirmations",raw,k),400,"INVALID_REQUEST");
        var noOp=FactAttemptHttpIntegrationTest.draft().put("businessDescription",DemoFactDialogueAdapter.COMPLETE).put("expectedDataVersion",1);assertThat(send("PUT",app(p),noOp.toString(),key()).statusCode()).isEqualTo(200);
        success(send("POST",p+"/confirmations",q.toString(),k));
        p=attempt(DemoFactDialogueAdapter.COMPLETE);q=request(ready(p));noOp.put("industry","Other");assertThat(send("PUT",app(p),noOp.toString(),key()).statusCode()).isEqualTo(200);code(send("POST",p+"/confirmations",q.toString(),key()),409,"DATA_VERSION_CONFLICT");
    }
    @Test void concurrentKeysAndIdenticalReplays()throws Exception {
        for(boolean same:List.of(false,true)) {
            String p=attempt(DemoFactDialogueAdapter.COMPLETE),raw=request(ready(p)).toString(),k=key();var start=new CountDownLatch(1);
            try(var pool=Executors.newFixedThreadPool(2)) {
                var one=pool.submit(()->{start.await();return send("POST",p+"/confirmations",raw,k);});
                var two=pool.submit(()->{start.await();return send("POST",p+"/confirmations",raw,same?k:key());});start.countDown();var a=one.get(10,TimeUnit.SECONDS);var b=two.get(10,TimeUnit.SECONDS);
                if(same){assertThat(a.statusCode()).isEqualTo(201);assertThat(b.body()).isEqualTo(a.body());}else assertThat(List.of(a.statusCode(),b.statusCode())).containsExactlyInAnyOrder(201,409);
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE attempt_id=?",Integer.class,id(p))).isEqualTo(1);
        }
    }
    @Test void bothPutRaceOrdersUseCommittedVersionAndKeepHistoricalSnapshot()throws Exception {
        for(boolean confirmationFirst:List.of(false,true)) {
            String p=attempt(DemoFactDialogueAdapter.COMPLETE);var q=request(ready(p));UUID appId=id(app(p));
            var edit=FactAttemptHttpIntegrationTest.draft().put("businessDescription",DemoFactDialogueAdapter.COMPLETE).put("expectedDataVersion",1).put("industry","Updated");
            var held=new CountDownLatch(1);var release=new CountDownLatch(1);
            try(var pool=Executors.newFixedThreadPool(2)) {
                var first=pool.submit(()->tx.execute(t->{
                    if(confirmationFirst)confirmations.confirm(appId,id(p),UUID.randomUUID(),q);
                    else applications.update(appId,UUID.randomUUID(),mapper.convertValue(edit,com.nurlan.loanassistant.application.UpdateApplicationRequest.class));
                    held.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("release timeout");}catch(InterruptedException e){throw new RuntimeException(e);}return true;
                }));
                assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                var second=pool.submit(()->confirmationFirst?send("PUT",app(p),edit.toString(),key()):send("POST",p+"/confirmations",q.toString(),key()));
                try {
                    long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);boolean waiting=false;
                    while(System.nanoTime()<deadline){if(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock' AND query LIKE '%application_drafts%'",Integer.class)>0){waiting=true;break;}Thread.onSpinWait();}
                    assertThat(waiting).as("contender reached application row lock").isTrue();
                }finally{release.countDown();}
                assertThat(first.get(10,TimeUnit.SECONDS)).isTrue();var r=second.get(10,TimeUnit.SECONDS);
                if(confirmationFirst){assertThat(r.statusCode()).isEqualTo(200);assertThat(body(send("GET",p,null,null)).path("state").asText()).isEqualTo("CONFIRMED");}
                else code(r,409,"DATA_VERSION_CONFLICT");
            }finally{release.countDown();}
        }
    }
    @Test void rollbackLeavesNoSnapshotOrKeyAndBudgetDoesNotAffectConfirmation()throws Exception {
        String p=attempt(DemoFactDialogueAdapter.COMPLETE);var q=request(ready(p));UUID k=UUID.randomUUID(),appId=id(app(p));
        tx.executeWithoutResult(t->{confirmations.confirm(appId,id(p),k,q);t.setRollbackOnly();});
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE attempt_id=?",Integer.class,id(p))).isZero();
        assertThat(body(send("GET",p,null,null)).path("state").asText()).isEqualTo("SUMMARY_READY");
        var before=jdbc.queryForList("SELECT * FROM ai_extractions WHERE attempt_id=?",id(p));
        jdbc.update("UPDATE ai_budget SET limit_usd=0 WHERE id=1");
        try{success(send("POST",p+"/confirmations",q.toString(),k.toString()));assertThat(jdbc.queryForList("SELECT * FROM ai_extractions WHERE attempt_id=?",id(p))).isEqualTo(before);}
        finally{jdbc.update("UPDATE ai_budget SET limit_usd=5 WHERE id=1");}
    }
    @Test void actionAndAttemptNamespacesAndInvalidReferencesReleaseKey()throws Exception {
        String p=attempt(DemoFactDialogueAdapter.INCOMPLETE),k=key();var question=advance(p,k);success(question);
        success(send("POST",p+"/answers",answer(body(question),DemoFactDialogueAdapter.ANSWER),k));
        var done=advance(p,key());success(done);var q=request(body(done));
        var forged=q.deepCopy();((ObjectNode)forged.path("facts").path("repaymentSource").path("candidates").get(0)).put("round",5);
        code(send("POST",p+"/confirmations",forged.toString(),k),400,"VALIDATION_FAILED");
        success(send("POST",app(p)+"/ai-extractions","{\"dataVersion\":1}",k));
        var second=send("POST",app(p)+"/fact-attempts","{\"dataVersion\":1}",k);success(second);
        success(send("POST",p+"/confirmations",q.toString(),k));
        String p2=second.headers().firstValue("location").orElseThrow();var s=advance(p2,k);success(s);
        success(send("POST",p2+"/answers",answer(body(s),DemoFactDialogueAdapter.ANSWER),k));
        success(send("POST",p2+"/confirmations",request(ready(p2)).toString(),k));
    }
}
