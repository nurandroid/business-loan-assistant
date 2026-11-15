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
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.nurlan.loanassistant.ai.AiExtractionRepository reservationOperations;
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
    Confirmed inheritedTextBase(String source)throws Exception {
        doAnswer(a->{
            var original=new DemoFactDialogueAdapter().process(a.getArgument(0));ObjectNode model=exact.valueToTree(original.result());
            ObjectNode text=(ObjectNode)model.path("facts").path("repaymentSource");text.put("value",source);
            ((ObjectNode)text.path("candidates").get(0)).put("submittedValue",source);
            return new FactDialogueResult(exact.treeToValue(model,FactModelResult.class),original.metadata());
        }).when(dialogue).process(any());
        var created=send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft().put("requestedAmount",600000).put("termMonths",12).put("businessDescription",DemoFactDialogueAdapter.COMPLETE).toString(),key());assertThat(created.statusCode()).isEqualTo(201);
        String app=created.headers().firstValue("location").orElseThrow(),p=send("POST",app+"/fact-attempts","{\"dataVersion\":1}",key()).headers().firstValue("location").orElseThrow();
        var summary=send("POST",p+"/advance","{\"expectedDataVersion\":1}",key());assertThat(summary.statusCode()).as(summary.body()).isEqualTo(201);
        ObjectNode facts=body(summary).path("facts").deepCopy();((ObjectNode)facts.path("repaymentSource")).put("value","BUSINESS");
        var root=send("POST",p+"/confirmations",JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts).toString(),key());assertThat(root.statusCode()).as(root.body()).isEqualTo(201);
        assertThat(body(root).path("facts").path("repaymentSource").path("candidates")).hasSize(2);
        return new Confirmed(app,body(root).path("confirmationId").asText(),p);
    }
    ObjectNode omitInheritedTextAudit(JsonNode base) {
        ObjectNode facts=base.path("facts").deepCopy(),text=(ObjectNode)facts.path("repaymentSource");var refs=exact.createArrayNode();
        for(JsonNode c:text.path("candidates"))if(!c.path("origin").asText().equals("USER_EDIT"))refs.add(c.deepCopy());
        text.set("candidates",refs);return JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts);
    }
    void inheritedTextNoOpAndMixedCorrection(String source)throws Exception {
        var c=inheritedTextBase(source);String location=c.attempt()+"/confirmations/"+c.confirmation();var before=send("GET",location,null,null);var base=body(before);
        UUID root=UUID.fromString(c.confirmation());var stored=jdbc.queryForMap("SELECT facts::text,actor,confirmed_at,changed_facts::text,response_body FROM fact_confirmations WHERE confirmation_id=?",root);
        String analysisKey=key();var analysis=send("POST",c.app()+"/analyses",request(c),analysisKey);assertThat(analysis.statusCode()).isEqualTo(201);
        String manager=review(c,body(analysis));var eligibility=body(send("GET",manager,null,null)).path("eligibility");assertThat(eligibility.path("takeAvailable").asBoolean()).isTrue();
        var q=omitInheritedTextAudit(base);String k=key();code(send("POST",path(c),q.toString(),k),409,"NO_FACT_CHANGES");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE supersedes_confirmation_id=?",Integer.class,root)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE application_id=? AND idempotency_key=?",Integer.class,uuid(c.app()),UUID.fromString(k))).isZero();
        assertThat(send("GET",location,null,null).body()).isEqualTo(before.body());assertThat(body(send("GET",manager,null,null)).path("eligibility")).isEqualTo(eligibility);
        assertThat(jdbc.queryForMap("SELECT facts::text,actor,confirmed_at,changed_facts::text,response_body FROM fact_confirmations WHERE confirmation_id=?",root)).isEqualTo(stored);
        ((ObjectNode)q.path("facts").path("operatingExpenses")).put("value",600001);
        var changed=send("POST",path(c),q.toString(),k);assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);UUID next=UUID.fromString(body(changed).path("confirmationId").asText());
        assertThat(body(changed).path("facts").path("repaymentSource")).isEqualTo(base.path("facts").path("repaymentSource"));
        assertThat(jdbc.queryForObject("SELECT changed_facts::text FROM fact_confirmations WHERE confirmation_id=?",String.class,next)).isEqualTo("[\"operatingExpenses\"]");
        assertThat(jdbc.queryForMap("SELECT facts::text,actor,confirmed_at,changed_facts::text,response_body FROM fact_confirmations WHERE confirmation_id=?",root)).isEqualTo(stored);
        assertThat(send("POST",path(c),q.toString(),k).body()).isEqualTo(changed.body());assertThat(send("POST",c.app()+"/analyses",request(c),analysisKey).body()).isEqualTo(analysis.body());
        var forged=q.deepCopy();((ObjectNode)forged.path("facts").path("repaymentSource").path("candidates").get(0)).put("submittedValue","BUSINESS");
        code(send("POST",path(c),forged.toString(),k),400,"VALIDATION_FAILED"); // immutable references checked before replay/live checks
    }
    @Test void inheritedCaseDifferentTextSourceIsHttpNoOpAndCopiedInMixedCorrection()throws Exception {inheritedTextNoOpAndMixedCorrection("business");}
    @Test void inheritedWhitespaceDifferentTextSourceIsHttpNoOpAndCopiedInMixedCorrection()throws Exception {inheritedTextNoOpAndMixedCorrection(" business ");}
    @Test void inheritedTextSourceRemovalAndExactValueChangeRemainRealCorrections()throws Exception {
        for(boolean removeSource:List.of(true,false)) {
            var c=inheritedTextBase("business");var base=body(send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null));var q=omitInheritedTextAudit(base);
            ObjectNode text=(ObjectNode)q.path("facts").path("repaymentSource");if(removeSource)text.putArray("candidates");else text.put("value"," BUSINESS ");
            var r=send("POST",path(c),q.toString(),key());assertThat(r.statusCode()).as(r.body()).isEqualTo(201);var result=body(r).path("facts").path("repaymentSource");
            assertThat(result.path("value").asText()).isEqualTo(removeSource?"BUSINESS":" BUSINESS ");assertThat(result.path("candidates")).hasSize(1);assertThat(result.path("candidates").get(0).path("origin").asText()).isEqualTo("USER_EDIT");
            assertThat(jdbc.queryForObject("SELECT changed_facts::text FROM fact_confirmations WHERE confirmation_id=?",String.class,UUID.fromString(body(r).path("confirmationId").asText()))).isEqualTo("[\"repaymentSource\"]");
        }
    }
    Confirmed auditBase(boolean supportingSource)throws Exception {
        if(!supportingSource)return confirmed();
        // A genuine primary confirmation can retain one of two supporting source
        // references; that evidence change appends USER_EDIT at the same value.
        doAnswer(a->{
            var original=new DemoFactDialogueAdapter().process(a.getArgument(0));
            ObjectNode model=exact.valueToTree(original.result());var candidates=(ArrayNode)model.path("facts").path("monthlyRevenue").path("candidates");
            ObjectNode second=candidates.get(0).deepCopy();second.put("quote","900000");candidates.add(second);
            return new FactDialogueResult(exact.treeToValue(model,FactModelResult.class),original.metadata());
        }).when(dialogue).process(any());
        var created=send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft().put("requestedAmount",600000).put("termMonths",12).put("businessDescription",DemoFactDialogueAdapter.COMPLETE).toString(),key());
        assertThat(created.statusCode()).isEqualTo(201);String app=created.headers().firstValue("location").orElseThrow();
        var t=send("POST",app+"/fact-attempts","{\"dataVersion\":1}",key());String p=t.headers().firstValue("location").orElseThrow();
        var summary=send("POST",p+"/advance","{\"expectedDataVersion\":1}",key());assertThat(summary.statusCode()).as(summary.body()).isEqualTo(201);
        ObjectNode facts=body(summary).path("facts").deepCopy();((ArrayNode)facts.path("monthlyRevenue").path("candidates")).remove(1);
        var root=send("POST",p+"/confirmations",JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts).toString(),key());assertThat(root.statusCode()).as(root.body()).isEqualTo(201);
        assertThat(body(root).path("facts").path("monthlyRevenue").path("candidates")).hasSize(2);
        return new Confirmed(app,body(root).path("confirmationId").asText(),p);
    }
    ObjectNode omitRevenueAudit(JsonNode base) {
        ObjectNode facts=base.path("facts").deepCopy();ObjectNode revenue=(ObjectNode)facts.path("monthlyRevenue");var selected=exact.createArrayNode();
        for(JsonNode c:revenue.path("candidates"))if(!c.path("origin").asText().equals("USER_EDIT"))selected.add(c.deepCopy());
        revenue.set("candidates",selected);revenue.put("value",revenue.path("value").decimalValue().setScale(2));
        return JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts);
    }
    void auditOmissionNoOpPreservesMaterials(boolean supportingSource)throws Exception {
        var c=auditBase(supportingSource);String location=c.attempt()+"/confirmations/"+c.confirmation();var root=send("GET",location,null,null);
        var q=omitRevenueAudit(body(root));String k=key(),analysisKey=key();var a=send("POST",c.app()+"/analyses",request(c),analysisKey);assertThat(a.statusCode()).isEqualTo(201);
        String manager=review(c,body(a));var eligibility=body(send("GET",manager,null,null)).path("eligibility");assertThat(eligibility.path("takeAvailable").asBoolean()).isTrue();
        code(send("POST",path(c),q.toString(),k),409,"NO_FACT_CHANGES");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE attempt_id=?",Integer.class,uuid(c.attempt()))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE supersedes_confirmation_id=?",Integer.class,UUID.fromString(c.confirmation()))).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE application_id=? AND idempotency_key=?",Integer.class,uuid(c.app()),UUID.fromString(k))).isZero();
        assertThat(body(send("GET",manager,null,null)).path("eligibility")).isEqualTo(eligibility);assertThat(send("GET",location,null,null).body()).isEqualTo(root.body());
        String takeKey=key(),takeRequest="{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\"}";var take=send("POST",manager+"/take",takeRequest,takeKey);assertThat(take.statusCode()).isEqualTo(201);
        ((ObjectNode)q.path("facts").path("operatingExpenses")).put("value",600001);
        var changed=send("POST",path(c),q.toString(),k);assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
        assertThat(send("POST",path(c),q.toString(),k).body()).isEqualTo(changed.body());
        assertThat(send("POST",c.app()+"/analyses",request(c),analysisKey).body()).isEqualTo(a.body());
        var takeReplay=send("POST",manager+"/take",takeRequest,takeKey);assertThat(takeReplay.body()).isEqualTo(take.body());assertThat(takeReplay.headers().firstValue("location")).isEqualTo(take.headers().firstValue("location"));
    }
    @Test void omittedAuditWithSourceIsHttpNoOpAndDoesNotClaimKeyOrEligibility()throws Exception {auditOmissionNoOpPreservesMaterials(true);}
    @Test void omittedOnlyAuditIsHttpNoOpAndDoesNotClaimKeyOrEligibility()throws Exception {auditOmissionNoOpPreservesMaterials(false);}
    @Test void mixedCorrectionPreservesOmittedAuditOwnershipAndExactLargeValue()throws Exception {
        for(boolean supportingSource:List.of(false,true)) {
            var c=auditBase(supportingSource);
            if(!supportingSource){var seed=send("POST",path(c),correction(c,"9007199254740993.27").toString(),key());assertThat(seed.statusCode()).isEqualTo(201);c=new Confirmed(c.app(),body(seed).path("confirmationId").asText(),c.attempt());}
            var before=send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null);var base=body(before);
            var auditOwner=jdbc.queryForMap("SELECT actor,confirmed_at,changed_facts::text FROM fact_confirmations WHERE confirmation_id=?",UUID.fromString(c.confirmation()));
            var q=omitRevenueAudit(base);((ObjectNode)q.path("facts").path("operatingExpenses")).put("value",600001);
            var r=send("POST",path(c),q.toString(),key());assertThat(r.statusCode()).as(r.body()).isEqualTo(201);UUID next=UUID.fromString(body(r).path("confirmationId").asText());
            assertThat(body(r).path("facts").path("monthlyRevenue")).isEqualTo(base.path("facts").path("monthlyRevenue"));
            assertThat(jdbc.queryForObject("SELECT changed_facts::text FROM fact_confirmations WHERE confirmation_id=?",String.class,next)).isEqualTo("[\"operatingExpenses\"]");
            assertThat(jdbc.queryForMap("SELECT actor,confirmed_at,changed_facts::text FROM fact_confirmations WHERE confirmation_id=?",UUID.fromString(c.confirmation()))).isEqualTo(auditOwner);
            assertThat(send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null).body()).isEqualTo(before.body());
            if(!supportingSource){assertThat(jdbc.queryForObject("SELECT facts->'monthlyRevenue'->>'value' FROM fact_confirmations WHERE confirmation_id=?",String.class,next)).isEqualTo("9007199254740993.27");assertThat(body(r).path("facts").path("monthlyRevenue").path("candidates").get(0).path("submittedValue").decimalValue()).isEqualByComparingTo("9007199254740993.27");}
        }
    }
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
            if(action.equals("ANALYSIS")&&!correctionFirst)continue; // covered by reservationLockReallyBlocksCorrection below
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
    @Test void reservationLockReallyBlocksCorrectionBeforeProviderStarts()throws Exception {
        var c=confirmed();String raw=correction(c,"800000").toString();
        var reservationHeld=new CountDownLatch(1);var releaseReservation=new CountDownLatch(1);
        var providerEntered=new CountDownLatch(1);var releaseProvider=new CountDownLatch(1);var first=new java.util.concurrent.atomic.AtomicBoolean(true);
        doAnswer(inv->{var budget=inv.callRealMethod();if(first.getAndSet(false)){reservationHeld.countDown();assertThat(releaseReservation.await(10,TimeUnit.SECONDS)).isTrue();}return budget;}).when(reservationOperations).lockBudget();
        when(adapter.analyze(any())).thenAnswer(inv->{providerEntered.countDown();assertThat(releaseProvider.await(10,TimeUnit.SECONDS)).isTrue();return new AnalysisResult(report(),usage(1,100L,200L));});
        try(var pool=Executors.newFixedThreadPool(2)) {
            var analysis=pool.submit(()->send("POST",c.app()+"/analyses",request(c),key()));assertThat(reservationHeld.await(10,TimeUnit.SECONDS)).isTrue();
            // The actual reservation transaction holds application then budget;
            // no provider has been invoked and the correction must wait in PG.
            var correction=pool.submit(()->send("POST",path(c),raw,key()));
            try{waitForApplicationLock();assertThat(correction.isDone()).isFalse();assertThat(providerEntered.getCount()).isEqualTo(1);}finally{releaseReservation.countDown();}
            assertThat(providerEntered.await(10,TimeUnit.SECONDS)).isTrue();var changed=correction.get(10,TimeUnit.SECONDS);assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
            assertThat(jdbc.queryForObject("SELECT status FROM ai_extractions WHERE application_id=? AND purpose='CREDIT_ANALYSIS'",String.class,uuid(c.app()))).isEqualTo("RUNNING");
            releaseProvider.countDown();assertThat(body(analysis.get(10,TimeUnit.SECONDS)).path("status").asText()).isEqualTo("SUCCEEDED");
        }finally{releaseReservation.countDown();releaseProvider.countDown();doCallRealMethod().when(reservationOperations).lockBudget();}
    }
    private record SqlCorrection(UUID id,UUID app,UUID attempt,int version,int rounds,UUID operation,UUID parent,
            java.time.OffsetDateTime at,ObjectNode intent,ObjectNode facts) {}
    private SqlCorrection sqlCorrection(Confirmed source,UUID id,UUID parent)throws Exception {
        var row=jdbc.queryForMap("SELECT operation_id,processed_rounds,response_body,normalized_request FROM fact_confirmations WHERE confirmation_id=?",UUID.fromString(source.confirmation()));
        ObjectNode intentFacts=exact.readTree((String)row.get("response_body")).path("facts").deepCopy();((ObjectNode)intentFacts.path("monthlyRevenue")).put("value",800001);
        ObjectNode intent=JSON.createObjectNode().put("expectedDataVersion",1).set("facts",intentFacts);
        ObjectNode facts=intentFacts.deepCopy(),revenue=(ObjectNode)facts.path("monthlyRevenue");
        revenue.putArray("candidates").addObject().put("origin","USER_EDIT").put("dataVersion",1).put("attemptId",uuid(source.attempt()).toString())
            .putNull("round").putNull("quote").put("submittedValue",800001).put("period","MONTH");
        if(parent==null){intent=(ObjectNode)exact.readTree((String)row.get("normalized_request"));facts=exact.readTree((String)row.get("response_body")).path("facts").deepCopy();}
        return new SqlCorrection(id,uuid(source.app()),uuid(source.attempt()),1,(Integer)row.get("processed_rounds"),(UUID)row.get("operation_id"),parent,
            jdbc.queryForObject("SELECT clock_timestamp()",java.time.OffsetDateTime.class),intent,facts);
    }
    private void insertCorrection(SqlCorrection c) {
        String location="/api/applications/"+c.app()+"/fact-attempts/"+c.attempt()+"/confirmations/"+c.id();
        var response=JSON.createObjectNode().put("confirmationId",c.id().toString()).put("applicationId",c.app().toString()).put("attemptId",c.attempt().toString())
            .put("dataVersion",c.version()).put("processedRounds",c.rounds()).put("confirmedAt",c.at().toInstant().toString());
        if(c.parent()!=null)response.put("supersedesConfirmationId",c.parent().toString());response.set("facts",c.facts());
        String normalized=new com.nurlan.loanassistant.facts.FactConfirmationValidator().parseCorrection(c.intent()).normalized();
        jdbc.update("""
            INSERT INTO fact_confirmations(confirmation_id,application_id,attempt_id,data_version,processed_rounds,operation_id,confirmed_at,
              actor,changed_facts,normalized_request,facts,idempotency_key,response_location,response_body,supersedes_confirmation_id)
            VALUES(?,?,?,?,?,?,?,'ENTREPRENEUR_DEMO','["monthlyRevenue"]'::jsonb,?,?::jsonb,?,?,?,?)
            """,c.id(),c.app(),c.attempt(),c.version(),c.rounds(),c.operation(),c.at(),c.parent()==null?normalized:c.attempt()+"/"+c.parent()+"/"+normalized,c.facts().toString(),UUID.randomUUID(),location,response.toString(),c.parent());
    }
    private void sqlRejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable action,String state,String diagnostic) {
        Throwable failure=catchThrowable(action);assertThat(failure).isInstanceOf(DataAccessException.class);
        Throwable cause=failure;while(cause!=null&&!(cause instanceof java.sql.SQLException))cause=cause.getCause();
        assertThat(cause).as("PostgreSQL diagnostic must be available").isInstanceOf(java.sql.SQLException.class);
        var sql=(java.sql.SQLException)cause;assertThat(sql.getSQLState()).isEqualTo(state);assertThat(sql.getMessage()).contains(diagnostic);
    }
    @Test void directSqlCannotForkCycleCrossBindOrActOrReserveOnAncestor()throws Exception {
        var c=confirmed();var other=confirmed();UUID app=uuid(c.app()),attempt=uuid(c.attempt()),root=UUID.fromString(c.confirmation());
        sqlRejected(()->insertCorrection(sqlCorrection(c,UUID.randomUUID(),UUID.randomUUID())),"P0002","guard_fact_correction()");
        // Target-side application/attempt/source/facts/body are all valid; only
        // the predecessor belongs to a different chain/application.
        sqlRejected(()->insertCorrection(sqlCorrection(other,UUID.randomUUID(),root)),"P0001","Invalid correction parent or live binding");
        String p=send("POST",c.app()+"/fact-attempts","{\"dataVersion\":1}",key()).headers().firstValue("location").orElseThrow();
        var summary=body(send("POST",p+"/advance","{\"expectedDataVersion\":1}",key()));
        var independent=send("POST",p+"/confirmations",JSON.createObjectNode().put("expectedDataVersion",1).set("facts",summary.path("facts")).toString(),key());assertThat(independent.statusCode()).isEqualTo(201);
        var sameAppOtherAttempt=new Confirmed(c.app(),body(independent).path("confirmationId").asText(),p);
        sqlRejected(()->insertCorrection(sqlCorrection(sameAppOtherAttempt,UUID.randomUUID(),root)),"P0001","Invalid correction parent or live binding");
        sqlRejected(()->insertCorrection(sqlCorrection(c,root,root)),"P0001","Invalid correction parent or live binding");
        sqlRejected(()->insertCorrection(sqlCorrection(c,UUID.randomUUID(),null)),"23505","fact_confirmation_root");
        var analysis=body(send("POST",c.app()+"/analyses",request(c),key()));
        var valid=sqlCorrection(c,UUID.randomUUID(),root);insertCorrection(valid); // committed positive fixture control, including deferred pair
        assertThat(body(send("GET",c.attempt()+"/confirmations/"+valid.id(),null,null)).path("confirmationId").asText()).isEqualTo(valid.id().toString());
        sqlRejected(()->insertCorrection(sqlCorrection(c,UUID.randomUUID(),root)),"P0001","Invalid correction parent or live binding");
        sqlRejected(()->jdbc.update("UPDATE fact_confirmations SET supersedes_confirmation_id=? WHERE confirmation_id=?",valid.id(),root),"P0001","Application versions are immutable");
        UUID op=UUID.fromString(analysis.path("operationId").asText());
        sqlRejected(()->jdbc.update("""
            INSERT INTO manager_actions(action_id,application_id,analysis_operation_id,data_version,confirmation_id,product_version,action,from_status,to_status)
            VALUES(?,?,?,1,?,?,'TAKE','NEW','IN_PROGRESS')
            """,UUID.randomUUID(),app,op,root,active.productVersion()),"P0001","Invalid or superseded manager analysis binding");
        for(String product:List.of(active.productVersion(),"correction-other-v1")) {
            if(!product.equals(active.productVersion()))registry.register(new com.nurlan.loanassistant.credit.LoanTerms(product,active.calculationVersion(),active.currency(),active.annualRatePercent(),active.repaymentType(),active.paymentFrequency(),active.minAmount(),active.maxAmount(),active.minTermMonths(),active.maxTermMonths()));
            sqlRejected(()->jdbc.update("""
                INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,purpose,confirmation_id,product_version,repayment_plan,mode,status,accounting_status)
                SELECT ?,application_id,data_version,?,'CREDIT_ANALYSIS',confirmation_id,?,repayment_plan,'DEMO','RUNNING','NOT_APPLICABLE' FROM ai_extractions WHERE operation_id=?
                """,UUID.randomUUID(),UUID.randomUUID(),product,op),"P0001","Cannot reserve analysis for historical or superseded confirmation");
        }
    }
    @Test void directSqlRejectsHistoricalVersionWithOtherwiseValidResponse()throws Exception {
        var c=confirmed();var fixture=sqlCorrection(c,UUID.randomUUID(),UUID.fromString(c.confirmation()));
        var edit=FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion",1).put("industry","Updated");assertThat(send("PUT",c.app(),edit.toString(),key()).statusCode()).isEqualTo(200);
        sqlRejected(()->insertCorrection(fixture),"P0001","Invalid correction parent or live binding");
    }
    @Test void directSqlRejectsSourceOperationAndRoundMismatchIndividually()throws Exception {
        var created=send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft().put("businessDescription",DemoFactDialogueAdapter.INCOMPLETE).toString(),key());String app=created.headers().firstValue("location").orElseThrow();
        String p=send("POST",app+"/fact-attempts","{\"dataVersion\":1}",key()).headers().firstValue("location").orElseThrow();
        var question=body(send("POST",p+"/advance","{\"expectedDataVersion\":1}",key())).path("dialogue").get(0).path("question");
        var answer=JSON.createObjectNode().put("round",1).put("questionId",question.path("questionId").asText()).put("answer",DemoFactDialogueAdapter.ANSWER);
        assertThat(send("POST",p+"/answers",answer.toString(),key()).statusCode()).isEqualTo(201);
        var summary=body(send("POST",p+"/advance","{\"expectedDataVersion\":1}",key()));var root=send("POST",p+"/confirmations",JSON.createObjectNode().put("expectedDataVersion",1).set("facts",summary.path("facts")).toString(),key());assertThat(root.statusCode()).isEqualTo(201);
        var c=new Confirmed(app,body(root).path("confirmationId").asText(),p);var valid=sqlCorrection(c,UUID.randomUUID(),UUID.fromString(c.confirmation()));assertThat(valid.rounds()).isEqualTo(1);
        UUID earlier=jdbc.queryForObject("SELECT operation_id FROM ai_extractions WHERE attempt_id=? AND expected_round=0 AND status='SUCCEEDED'",UUID.class,uuid(p));
        var wrongOperation=new SqlCorrection(valid.id(),valid.app(),valid.attempt(),valid.version(),valid.rounds(),earlier,valid.parent(),valid.at(),valid.intent(),valid.facts());
        sqlRejected(()->insertCorrection(wrongOperation),"P0001","Invalid correction parent or live binding");
        var wrongRound=new SqlCorrection(valid.id(),valid.app(),valid.attempt(),valid.version(),0,valid.operation(),valid.parent(),valid.at(),valid.intent(),valid.facts());
        sqlRejected(()->insertCorrection(wrongRound),"P0001","Invalid correction parent or live binding");
        insertCorrection(valid); // same complete fixture succeeds when only the tested mismatch is removed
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
