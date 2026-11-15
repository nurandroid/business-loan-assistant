package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.ai.*;
import com.nurlan.loanassistant.application.*;
import com.nurlan.loanassistant.credit.*;
import com.nurlan.loanassistant.manager.*;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties="loan.ai.mode=DEMO")
@Testcontainers
class ManagerReviewHttpIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",DB::getJdbcUrl);p.add("spring.datasource.username",DB::getUsername);p.add("spring.datasource.password",DB::getPassword);
    }
    static final ObjectMapper JSON=new ObjectMapper().configure(com.fasterxml.jackson.core.JsonGenerator.Feature.ESCAPE_NON_ASCII,true);
    static final List<ObjectNode> CAPTURES=new CopyOnWriteArrayList<>();
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @MockitoSpyBean ApplicationRepository applications;
    @Autowired ApplicationService applicationService;
    @Autowired ManagerReviewService service;
    @Autowired LoanTerms active;
    @Autowired LoanProductRegistry products;
    @MockitoBean AnalysisAdapter adapter;
    AnalysisHttpIntegrationTest h;
    @BeforeEach void setup() {
        h=new AnalysisHttpIntegrationTest();h.port=port;h.active=active;
        reset(adapter);
        when(adapter.supports(any())).thenReturn(true); // explicit unrestricted test provider
        when(adapter.analyze(any())).thenReturn(new AnalysisResult(AnalysisHttpIntegrationTest.report(),AnalysisHttpIntegrationTest.usage(0,null,null)));
    }
    record Review(AnalysisHttpIntegrationTest.Confirmed confirmed, UUID app, UUID op, String path, JsonNode analysis) {}
    static String key(){return UUID.randomUUID().toString();}
    HttpResponse<String> send(String method,String path,String body,String key)throws Exception {
        var r=h.send(method,path,body,key);
        FactAttemptHttpIntegrationTest.capture(CAPTURES,method,path,r);return r;
    }
    JsonNode body(HttpResponse<String> r)throws Exception {return JSON.readTree(r.body());}
    Review review()throws Exception {
        var c=h.confirmed();var r=h.send("POST",c.app()+"/analyses",h.request(c),key());
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        var a=body(r);UUID app=UUID.fromString(a.path("applicationId").asText()),op=UUID.fromString(a.path("operationId").asText());
        return new Review(c,app,op,"/api/manager/applications/"+app+"/reviews/"+op,a);
    }
    String command(String status,String comment) {
        var b=JSON.createObjectNode().put("expectedDataVersion",1).put("expectedReviewStatus",status);
        if(comment!=null)b.put("comment",comment);
        try{return JSON.writeValueAsString(b);}catch(Exception e){throw new RuntimeException(e);}
    }
    HttpResponse<String> act(Review r,String action,String status,String comment,String key)throws Exception {
        return send("POST",r.path()+"/"+action,command(status,comment),key);
    }
    void code(HttpResponse<String> r,int status,String code)throws Exception {h.code(r,status,code);}
    int count(Review r) {return jdbc.queryForObject("SELECT count(*) FROM manager_actions WHERE analysis_operation_id=?",Integer.class,r.op());}
    ObjectNode edit(String industry) {return FactAttemptHttpIntegrationTest.draft().put("requestedAmount",600000).put("termMonths",12)
            .put("businessDescription",DemoFactDialogueAdapter.COMPLETE).put("expectedDataVersion",1).put("industry",industry);}
    @AfterAll static void captures()throws Exception {JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-manager-review-samples.json").toFile(),CAPTURES);}

    @Test void savedMaterialsProposalConfirmationAndHistoricalReads()throws Exception {
        var r=review();var snapshot=jdbc.queryForList("SELECT * FROM application_versions WHERE id=?",r.app());
        var budget=jdbc.queryForList("SELECT * FROM ai_budget");
        var before=body(send("GET",r.path(),null,null));
        assertThat(before.path("applicationVersion").path("dataVersion").asInt()).isEqualTo(1);
        assertThat(before.path("attempt").path("facts").path("monthlyRevenue").path("value").asInt()).isEqualTo(900000);
        assertThat(before.path("confirmation").path("facts").path("monthlyRevenue").path("value").asInt()).isEqualTo(700000);
        assertThat(before.path("attempt").path("attemptId")).isEqualTo(before.path("confirmation").path("attemptId"));
        assertThat(before.path("analysis")).isEqualTo(r.analysis());
        assertThat(before.path("analysis").path("repaymentPlan").path("schedule")).hasSize(12);
        assertThat(before.path("reviewStatus").asText()).isEqualTo("NEW");assertThat(count(r)).isZero();
        assertThat(jdbc.queryForList("SELECT * FROM ai_budget")).isEqualTo(budget);
        assertThat(send("PUT",r.confirmed().app(),edit("Changed").toString(),key()).statusCode()).isEqualTo(200);
        var after=body(send("GET",r.path(),null,null));
        for(String f:List.of("applicationVersion","attempt","confirmation","analysis"))assertThat(after.path(f)).isEqualTo(before.path(f));
        assertThat(after.path("currentDataVersion").asInt()).isEqualTo(2);assertThat(after.path("isCurrentDataVersion").asBoolean()).isFalse();
        assertThat(jdbc.queryForList("SELECT * FROM application_versions WHERE id=? AND data_version=1",r.app())).isEqualTo(snapshot);
        code(act(r,"take","NEW",null,key()),409,"DATA_VERSION_CONFLICT");
        var all=body(send("GET","/api/manager/reviews?scope=all",null,null));
        assertThat(all.findValuesAsText("analysisOperationId")).contains(r.op().toString());
        assertThat(body(send("GET","/api/manager/reviews",null,null)).findValuesAsText("analysisOperationId")).doesNotContain(r.op().toString());
    }

    @Test void fullSavedDialogueAndProposalAreNotTruncated()throws Exception {
        var created=h.send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft().put("requestedAmount",600000).put("termMonths",12).put("businessDescription",DemoFactDialogueAdapter.INCOMPLETE).toString(),key());
        String app=created.headers().firstValue("location").orElseThrow();
        var attempt=h.send("POST",app+"/fact-attempts","{\"dataVersion\":1}",key());String p=attempt.headers().firstValue("location").orElseThrow();
        var first=h.body(h.send("POST",p+"/advance","{\"expectedDataVersion\":1}",key()));
        String answer=new FactDialogueHttpIntegrationTest().answer(first,"  "+DemoFactDialogueAdapter.ANSWER+"  ");
        assertThat(h.send("POST",p+"/answers",answer,key()).statusCode()).isEqualTo(201);
        var summary=h.body(h.send("POST",p+"/advance","{\"expectedDataVersion\":1}",key()));
        var request=JSON.createObjectNode().put("expectedDataVersion",1);request.set("facts",summary.path("facts"));
        var confirmation=h.body(h.send("POST",p+"/confirmations",request.toString(),key()));
        var analysisRequest=JSON.createObjectNode().put("expectedDataVersion",1).put("confirmationId",confirmation.path("confirmationId").asText()).put("expectedProductVersion",active.productVersion());
        var analysis=h.body(h.send("POST",app+"/analyses",analysisRequest.toString(),key()));
        String path="/api/manager/applications/"+analysis.path("applicationId").asText()+"/reviews/"+analysis.path("operationId").asText();
        var materials=body(send("GET",path,null,null));
        assertThat(materials.path("attempt")).isEqualTo(h.body(h.send("GET",p,null,null)));
        assertThat(materials.path("attempt").path("dialogue")).hasSize(1);
        assertThat(materials.path("attempt").path("dialogue").get(0).path("answer").path("text").asText()).isEqualTo("  "+DemoFactDialogueAdapter.ANSWER+"  ");
        assertThat(materials.path("analysis")).isEqualTo(analysis);assertThat(materials.path("confirmation")).isEqualTo(confirmation);
    }

    @Test void multiQueryMaterialsUseOneSnapshotAcrossConcurrentAction()throws Exception {
        var r=review();var read=new CountDownLatch(1);var release=new CountDownLatch(1);
        doAnswer(inv->{var value=inv.callRealMethod();read.countDown();assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();return value;}).when(applications).find(r.app());
        try(var pool=Executors.newSingleThreadExecutor()) {
            var pending=pool.submit(()->send("GET",r.path(),null,null));
            try {
                assertThat(read.await(5,TimeUnit.SECONDS)).isTrue();assertThat(act(r,"take","NEW",null,key()).statusCode()).isEqualTo(201);
            } finally {release.countDown();}
            var saved=body(pending.get(10,TimeUnit.SECONDS));assertThat(saved.path("reviewStatus").asText()).isEqualTo("NEW");assertThat(saved.path("actions")).isEmpty();
            assertThat(body(send("GET",r.path(),null,null)).path("reviewStatus").asText()).isEqualTo("IN_PROGRESS");
        } finally {release.countDown();}
    }

    @Test void listAllVerdictsStatusesFilteringAndStrictQueries()throws Exception {
        var ids=new ArrayList<String>();
        for(var verdict:AnalysisReport.Verdict.values()) {
            var original=AnalysisHttpIntegrationTest.report();
            var stops=verdict==AnalysisReport.Verdict.NOT_RECOMMENDED?List.of(new AnalysisReport.StopFactor(AnalysisReport.StopKind.PERSONAL_CONSUMER_PURPOSE,"Fixture stop",List.of("/application/loanPurpose"))):List.<AnalysisReport.StopFactor>of();
            var missing=verdict==AnalysisReport.Verdict.INSUFFICIENT_INFORMATION?List.of(new AnalysisReport.Finding("Fixture uncertainty",List.of("/application/businessDescription"))):List.<AnalysisReport.Finding>of();
            when(adapter.analyze(any())).thenReturn(new AnalysisResult(new AnalysisReport(verdict,original.summary(),original.rationale(),original.positiveFactors(),original.riskFactors(),original.contradictions(),missing,stops,original.limitations()),AnalysisHttpIntegrationTest.usage(0,null,null)));
            var r=review();ids.add(r.op().toString());
        }
        var list=body(send("GET","/api/manager/reviews?scope=all&status=NEW",null,null));
        assertThat(list.findValuesAsText("analysisOperationId")).containsAll(ids);
        assertThat(list.findValuesAsText("verdict")).contains("RECOMMEND_FOR_REVIEW","NOT_RECOMMENDED","INSUFFICIENT_INFORMATION");
        // PostgreSQL timestamps are fixed to microseconds, parsed rather than lexically comparing fractions.
        var sorted=new ArrayList<JsonNode>();list.forEach(sorted::add);
        assertThat(sorted).isSortedAccordingTo(Comparator.comparing((JsonNode n)->java.time.Instant.parse(n.path("analysisCompletedAt").asText())).thenComparing(n->n.path("analysisOperationId").asText()));
        for(String q:List.of("?x=1","?scope=all&scope=all","?status=NEW&status=CLOSED"))code(send("GET","/api/manager/reviews"+q,null,null),400,"INVALID_REQUEST");
        for(String q:List.of("?scope=","?scope=ALL","?status=", "?status=new"))code(send("GET","/api/manager/reviews"+q,null,null),400,"VALIDATION_FAILED");
        for(String op:ids) {
            String app=jdbc.queryForObject("SELECT application_id::text FROM ai_extractions WHERE operation_id=?::uuid",String.class,op);
            assertThat(send("POST","/api/manager/applications/"+app+"/reviews/"+op+"/take",command("NEW",null),key()).statusCode()).isEqualTo(201);
        }
    }

    @Test void transitionsExactReplayAndNoApplicationAiBudgetMutation()throws Exception {
        var r=review();var draft=jdbc.queryForList("SELECT * FROM application_drafts WHERE id=?",r.app());var budget=jdbc.queryForList("SELECT * FROM ai_budget");
        String k=key();var take=act(r,"take","NEW","  Assigned\nreview  ",k);
        assertThat(take.statusCode()).as(take.body()).isEqualTo(201);assertThat(body(take).path("comment").asText()).isEqualTo("Assigned\nreview");
        assertThat(body(take).path("actor").asText()).isEqualTo("MANAGER_DEMO");
        String location=take.headers().firstValue("location").orElseThrow();
        assertThat(send("GET",location,null,null).body()).isEqualTo(take.body());
        code(act(r,"take","IN_PROGRESS",null,key()),409,"REVIEW_STATE_CONFLICT");
        code(act(r,"close","NEW","done",key()),409,"REVIEW_STATE_CONFLICT");
        var close=act(r,"close","IN_PROGRESS","done",key());assertThat(close.statusCode()).as(close.body()).isEqualTo(201);
        code(act(r,"close","CLOSED","done",key()),409,"REVIEW_STATE_CONFLICT");
        var replay=act(r,"take","NEW","Assigned\nreview",k);assertThat(replay.statusCode()).isEqualTo(201);
        assertThat(replay.body()).isEqualTo(take.body());assertThat(replay.headers().firstValue("location")).contains(location);
        assertThat(jdbc.queryForList("SELECT * FROM application_drafts WHERE id=?",r.app())).isEqualTo(draft);
        assertThat(jdbc.queryForList("SELECT * FROM ai_budget")).isEqualTo(budget);
        var materials=body(send("GET",r.path(),null,null));assertThat(materials.path("reviewStatus").asText()).isEqualTo("CLOSED");
        assertThat(materials.path("actions")).hasSize(2);assertThat(materials.path("actions").get(0)).isEqualTo(body(take));assertThat(materials.path("actions").get(1)).isEqualTo(body(close));
        assertThat(body(send("GET","/api/manager/reviews?status=CLOSED",null,null)).findValuesAsText("analysisOperationId")).contains(r.op().toString());
        assertThat(send("PUT",r.confirmed().app(),edit("New data").toString(),key()).statusCode()).isEqualTo(200);
        assertThat(act(r,"take","NEW","Assigned\nreview",k).body()).isEqualTo(take.body());
        assertThat(send("GET",location,null,null).body()).isEqualTo(take.body());assertThat(count(r)).isEqualTo(2);
        verify(adapter,times(1)).analyze(any());
    }

    @Test void directCloseOptionalTakeNormalizationAndNoopPut()throws Exception {
        for(String comment:Arrays.asList(null,""," \u2003 ")) {
            var r=review();var t=act(r,"take","NEW",comment,key());assertThat(t.statusCode()).as(t.body()).isEqualTo(201);assertThat(body(t).path("comment").isNull()).isTrue();
        }
        var r=review();String originalIndustry=jdbc.queryForObject("SELECT industry FROM application_drafts WHERE id=?",String.class,r.app());
        assertThat(send("PUT",r.confirmed().app(),edit(originalIndustry).toString(),key()).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT data_version FROM application_drafts WHERE id=?",Integer.class,r.app())).isEqualTo(1);
        var c=act(r,"close","NEW","Reviewed without take",key());assertThat(c.statusCode()).isEqualTo(201);assertThat(count(r)).isEqualTo(1);
        assertThat(body(c).path("fromStatus").asText()).isEqualTo("NEW");
    }

    @Test void tiedPostgresTimestampsStillHaveDeterministicActionOrder()throws Exception {
        var r=review();
        // Test-only DB clock seam: a trigger after the ordinary binding/time guard.
        jdbc.execute("CREATE FUNCTION test_manager_tied_clock() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN NEW.created_at='2026-11-15T00:00:00Z'::timestamptz; RETURN NEW; END; $$");
        jdbc.execute("CREATE TRIGGER zzz_test_manager_clock BEFORE INSERT ON manager_actions FOR EACH ROW EXECUTE FUNCTION test_manager_tied_clock()");
        try {
            var take=act(r,"take","NEW",null,key());var close=act(r,"close","IN_PROGRESS","complete",key());
            assertThat(take.statusCode()).isEqualTo(201);assertThat(close.statusCode()).isEqualTo(201);
            assertThat(body(take).path("createdAt")).isEqualTo(body(close).path("createdAt"));
            var history=body(send("GET",r.path(),null,null)).path("actions");assertThat(history).hasSize(2);
            assertThat(history.get(0)).isEqualTo(body(take));assertThat(history.get(1)).isEqualTo(body(close));
        } finally {jdbc.execute("DROP TRIGGER zzz_test_manager_clock ON manager_actions");jdbc.execute("DROP FUNCTION test_manager_tied_clock()");}
    }

    @Test void validationPrecedesReplayAndRejectedRequestsDoNotConsumeKeys()throws Exception {
        var r=review();String k=key();var taken=act(r,"take","NEW",null,k);assertThat(taken.statusCode()).isEqualTo(201);
        for(String raw:List.of("{}","[]","null","{",command("NEW",null)+" {}",
                "{\"expectedDataVersion\":1,\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\"}",
                "{\"expectedDataVersion\":\"1\",\"expectedReviewStatus\":\"NEW\"}",
                command("NEW",null).replace("}",",\"actor\":\"MANAGER_DEMO\"}"),
                command("NEW",null).replace("}",",\"comment\":7}")))code(send("POST",r.path()+"/take",raw,k),400,"INVALID_REQUEST");
        for(String raw:List.of(command("bad",null),command("NEW",null).replace(":1",":0"),command("NEW",null).replace(":1",":2147483648")))code(send("POST",r.path()+"/take",raw,k),400,"VALIDATION_FAILED");
        for(String comment:Arrays.asList(null,"","  "))code(act(r,"close","IN_PROGRESS",comment,k),400,"VALIDATION_FAILED");
        code(send("POST",r.path()+"/take",command("NEW",null),null),400,"INVALID_REQUEST");
        code(send("POST",r.path()+"/take",command("NEW",null),"bad"),400,"INVALID_REQUEST");
        code(send("POST",r.path()+"/take",command("NEW",null),key()+","+key()),400,"INVALID_REQUEST");
        code(act(r,"close","NEW","different action",k),409,"IDEMPOTENCY_KEY_CONFLICT");
        code(act(r,"take","NEW","different body",k),409,"IDEMPOTENCY_KEY_CONFLICT");
        code(send("POST",r.path().replace(r.op().toString(),UUID.randomUUID().toString())+"/take",command("NEW",null),k),409,"IDEMPOTENCY_KEY_CONFLICT");
        assertThat(count(r)).isEqualTo(1);
        var next=review();String reusable=key();code(act(next,"close","NEW",null,reusable),400,"VALIDATION_FAILED");
        assertThat(count(next)).isZero();assertThat(act(next,"close","NEW","valid",reusable).statusCode()).isEqualTo(201);
    }

    @Test void utf16OriginalLengthNulSurrogatesAndInternalContent()throws Exception {
        var r=review();String reusable=key();
        for(String text:List.of("x".repeat(2001)," ".repeat(2000)+"x","\u0000","\ud800","\udc00","\ud800x")) {
            code(act(r,"take","NEW",text,reusable),400,"VALIDATION_FAILED");assertThat(count(r)).isZero();
        }
        String pairs="\ud83d\ude00".repeat(1000);var ok=act(r,"take","NEW",pairs,reusable);
        assertThat(ok.statusCode()).as(ok.body()).isEqualTo(201);assertThat(body(ok).path("comment").asText()).isEqualTo(pairs);
        var next=review();String text=" \u2003hello\t\n world\ud83d\ude00 \u2003";
        var saved=act(next,"close","NEW",text,key());assertThat(body(saved).path("comment").asText()).isEqualTo(text.strip());
        var boundary=review();assertThat(act(boundary,"close","NEW","x".repeat(2000),key()).statusCode()).isEqualTo(201);
    }

    @Test void scopedNotFoundAndUnsuccessfulPurposesExcluded()throws Exception {
        var r=review();var other=review();
        code(send("GET",r.path().replace(r.app().toString(),other.app().toString()),null,null),404,"REVIEW_NOT_FOUND");
        code(send("GET",r.path().replace(r.app().toString(),UUID.randomUUID().toString()),null,null),404,"APPLICATION_NOT_FOUND");
        var action=act(r,"take","NEW",null,key());String location=action.headers().firstValue("location").orElseThrow();
        code(send("GET",location.replace(r.app().toString(),other.app().toString()).replace(r.op().toString(),other.op().toString()),null,null),404,"MANAGER_ACTION_NOT_FOUND");
        code(send("GET",location.replace(body(action).path("actionId").asText(),UUID.randomUUID().toString()),null,null),404,"MANAGER_ACTION_NOT_FOUND");
        code(send("GET",r.path().replace(r.op().toString(),"bad"),null,null),400,"INVALID_REQUEST");
        when(adapter.analyze(any())).thenThrow(new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,AnalysisHttpIntegrationTest.usage(0,null,null)));
        var c=h.confirmed();var failed=h.send("POST",c.app()+"/analyses",h.request(c),key());String failedOp=body(failed).path("operationId").asText();
        code(send("GET","/api/manager/applications/"+body(failed).path("applicationId").asText()+"/reviews/"+failedOp,null,null),404,"REVIEW_NOT_FOUND");
        var nonAnalysis=jdbc.queryForObject("SELECT operation_id FROM ai_extractions WHERE application_id=? AND purpose<>'CREDIT_ANALYSIS' LIMIT 1",UUID.class,r.app());
        code(send("GET",r.path().replace(r.op().toString(),nonAnalysis.toString()),null,null),404,"REVIEW_NOT_FOUND");
        assertThat(body(send("GET","/api/manager/reviews?scope=all",null,null)).findValuesAsText("analysisOperationId")).doesNotContain(failedOp,nonAnalysis.toString());
    }

    @Test void runningOperationAndBudgetLockDoNotBlockManagerOrTriggerRecovery()throws Exception {
        var r=review();UUID running=UUID.randomUUID();
        tx.executeWithoutResult(t->{applications.lock(r.app());jdbc.update("""
            INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,purpose,mode,status,accounting_status,sends)
            VALUES(?,?,1,?,'MONTHLY_REVENUE_EXTRACTION','DEMO','RUNNING','NOT_APPLICABLE',0)
            """,running,r.app(),UUID.randomUUID());jdbc.update("UPDATE application_drafts SET ai_status='RUNNING' WHERE id=?",r.app());});
        try(var conn=DB.createConnection("")) {
            conn.setAutoCommit(false);conn.createStatement().execute("SELECT * FROM ai_budget FOR UPDATE");
            assertThat(act(r,"take","NEW",null,key()).statusCode()).isEqualTo(201);
            conn.rollback();
        }
        assertThat(jdbc.queryForObject("SELECT status FROM ai_extractions WHERE operation_id=?",String.class,running)).isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("SELECT ai_status FROM application_drafts WHERE id=?",String.class,r.app())).isEqualTo("RUNNING");
        code(send("GET",r.path().replace(r.op().toString(),running.toString()),null,null),404,"REVIEW_NOT_FOUND");
    }

    @Test void runningSecondAnalysisDoesNotBlockExistingReview()throws Exception {
        var r=review();var attempt=h.send("POST",r.confirmed().app()+"/fact-attempts","{\"dataVersion\":1}",key());
        String path=attempt.headers().firstValue("location").orElseThrow();
        var summary=h.body(h.send("POST",path+"/advance","{\"expectedDataVersion\":1}",key()));
        var confirmationRequest=JSON.createObjectNode().put("expectedDataVersion",1);confirmationRequest.set("facts",summary.path("facts"));
        var confirmation=h.body(h.send("POST",path+"/confirmations",confirmationRequest.toString(),key()));
        var request=JSON.createObjectNode().put("expectedDataVersion",1).put("confirmationId",confirmation.path("confirmationId").asText()).put("expectedProductVersion",active.productVersion());
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(adapter.analyze(any())).thenAnswer(inv->{entered.countDown();assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();return new AnalysisResult(AnalysisHttpIntegrationTest.report(),AnalysisHttpIntegrationTest.usage(0,null,null));});
        try(var pool=Executors.newSingleThreadExecutor()) {
            var pending=pool.submit(()->h.send("POST",r.confirmed().app()+"/analyses",request.toString(),key()));
            try {
                assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
                String running=jdbc.queryForObject("SELECT operation_id::text FROM ai_extractions WHERE application_id=? AND status='RUNNING'",String.class,r.app());
                code(send("GET",r.path().replace(r.op().toString(),running),null,null),404,"REVIEW_NOT_FOUND");
                assertThat(body(send("GET","/api/manager/reviews",null,null)).findValuesAsText("analysisOperationId")).doesNotContain(running);
                assertThat(act(r,"take","NEW",null,key()).statusCode()).isEqualTo(201);
                assertThat(jdbc.queryForObject("SELECT status FROM ai_extractions WHERE operation_id=?::uuid",String.class,running)).isEqualTo("RUNNING");
            } finally {release.countDown();}
            assertThat(pending.get(10,TimeUnit.SECONDS).statusCode()).isEqualTo(201);
        } finally {release.countDown();}
    }

    @Test void duplicateHeaderAndUnsupportedMediaUseExistingEnvelopes()throws Exception {
        var r=review();var helper=new FactAttemptHttpIntegrationTest();helper.port=port;
        var duplicate=helper.send("POST",r.path()+"/take",command("NEW",null),"application/json",key(),key());
        FactAttemptHttpIntegrationTest.capture(CAPTURES,"POST",r.path()+"/take",duplicate);code(duplicate,400,"INVALID_REQUEST");
        var media=helper.send("POST",r.path()+"/take",command("NEW",null),"text/plain",key());
        FactAttemptHttpIntegrationTest.capture(CAPTURES,"POST",r.path()+"/take",media);code(media,415,"UNSUPPORTED_MEDIA_TYPE");
        assertThat(count(r)).isZero();
    }

    // Hold a real PostgreSQL application lock, then observe blocked backends before
    // releasing it. No sleeps or guessed timings determine which command is first.
    void blocked(int expected)throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(System.nanoTime()<deadline) {
            jdbc.execute("SELECT pg_stat_clear_snapshot()");
            int n=jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE '%application_drafts%'",Integer.class);
            if(n>=expected)return;Thread.sleep(10);
        }
        fail("Expected "+expected+" application-lock waiters");
    }
    void race(String secondAction,boolean sameKey)throws Exception {
        var r=review();String k=key();
        try(var conn=DB.createConnection("");var pool=Executors.newFixedThreadPool(2)) {
            conn.setAutoCommit(false);try(var stmt=conn.prepareStatement("SELECT * FROM application_drafts WHERE id=? FOR UPDATE")){stmt.setObject(1,r.app());stmt.executeQuery().close();}
            var first=pool.submit(()->act(r,"take","NEW",null,k));blocked(1);
            var second=pool.submit(()->act(r,secondAction,"NEW","close".equals(secondAction)?"done":null,sameKey?k:key()));blocked(2);
            conn.commit();var a=first.get(10,TimeUnit.SECONDS);var b=second.get(10,TimeUnit.SECONDS);
            assertThat(a.statusCode()).as(a.body()).isEqualTo(201);
            if(sameKey){assertThat(b.statusCode()).isEqualTo(201);assertThat(b.body()).isEqualTo(a.body());assertThat(b.headers().firstValue("location")).isEqualTo(a.headers().firstValue("location"));}
            else code(b,409,"REVIEW_STATE_CONFLICT");
            assertThat(count(r)).isEqualTo(1);
        }
    }
    @Test void concurrentDifferentKeysTakeExactlyOnce()throws Exception {race("take",false);}
    @Test void concurrentSameKeyReplaysOneEvent()throws Exception {race("take",true);}
    @Test void concurrentTakeCloseHonorsExpectedState()throws Exception {race("close",false);}

    @Test void putFirstThenActionAndActionFirstThenPut()throws Exception {
        var r=review();var edit=edit("PUT wins");
        try(var pool=Executors.newSingleThreadExecutor()) {
            var result=tx.execute(t->{applications.lock(r.app());applicationService.update(r.app(),UUID.randomUUID(),parseEdit(edit));
                var f=pool.submit(()->act(r,"take","NEW",null,key()));try{blocked(1);}catch(Exception e){throw new RuntimeException(e);}return f;});
            code(result.get(10,TimeUnit.SECONDS),409,"DATA_VERSION_CONFLICT");assertThat(count(r)).isZero();
        }
        var next=review();
        try(var pool=Executors.newSingleThreadExecutor()) {
            var result=tx.execute(t->{service.act(next.app(),next.op(),UUID.randomUUID(),"TAKE",new ManagerReview.Command(1,"NEW",null));
                var f=pool.submit(()->send("PUT",next.confirmed().app(),edit("Action wins").toString(),key()));try{blocked(1);}catch(Exception e){throw new RuntimeException(e);}return f;});
            assertThat(result.get(10,TimeUnit.SECONDS).statusCode()).isEqualTo(200);
            var materials=body(send("GET",next.path(),null,null));assertThat(materials.path("isCurrentDataVersion").asBoolean()).isFalse();assertThat(materials.path("actions")).hasSize(1);
        }
    }
    UpdateApplicationRequest parseEdit(ObjectNode input) {
        try{return new ObjectMapper().treeToValue(input,UpdateApplicationRequest.class);}catch(Exception e){throw new RuntimeException(e);}
    }

    @Test void boundedLockTimeoutSafeEnvelope()throws Exception {
        var r=review();try(var conn=DB.createConnection("")) {
            conn.setAutoCommit(false);try(var stmt=conn.prepareStatement("SELECT * FROM application_drafts WHERE id=? FOR UPDATE")){stmt.setObject(1,r.app());stmt.executeQuery().close();}
            code(act(r,"take","NEW",null,key()),409,"OPERATION_IN_PROGRESS");assertThat(count(r)).isZero();conn.rollback();
        }
    }

    @Test void rollbackAndDatabaseImmutabilityBindingAndCompletedResultGuards()throws Exception {
        var r=review();String k=key();
        jdbc.execute("CREATE FUNCTION test_reject_manager_result() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'private test text'; END; $$");
        jdbc.execute("CREATE TRIGGER test_reject_manager_result BEFORE INSERT ON manager_action_results FOR EACH ROW EXECUTE FUNCTION test_reject_manager_result()");
        try {var response=act(r,"take","NEW",null,k);code(response,500,"INTERNAL_ERROR");assertThat(response.body()).doesNotContain("private test text","SQL");}
        finally {jdbc.execute("DROP TRIGGER test_reject_manager_result ON manager_action_results");jdbc.execute("DROP FUNCTION test_reject_manager_result()");}
        assertThat(count(r)).isZero();assertThat(jdbc.queryForObject("SELECT count(*) FROM manager_action_results WHERE application_id=?",Integer.class,r.app())).isZero();
        assertThat(act(r,"take","NEW",null,k).statusCode()).isEqualTo(201);
        for(String table:List.of("manager_actions","manager_action_results")) {
            assertThatThrownBy(()->jdbc.update("DELETE FROM "+table+" WHERE application_id=?",r.app())).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThatThrownBy(()->jdbc.update("UPDATE "+table+" SET application_id=application_id WHERE application_id=?",r.app())).isInstanceOf(org.springframework.dao.DataAccessException.class);
        }
        var next=review();
        String insert="INSERT INTO manager_actions(action_id,application_id,analysis_operation_id,data_version,confirmation_id,product_version,action,from_status,to_status) VALUES(?,?,?,1,?,?,'TAKE','NEW','IN_PROGRESS')";
        assertThatThrownBy(()->jdbc.update(insert,UUID.randomUUID(),next.app(),next.op(),UUID.fromString(next.confirmed().confirmation()),active.productVersion())).isInstanceOf(org.springframework.dao.DataAccessException.class); // deferred missing replay
        assertThat(count(next)).isZero();
        assertThatThrownBy(()->jdbc.update(insert,UUID.randomUUID(),next.app(),r.op(),UUID.fromString(next.confirmed().confirmation()),active.productVersion())).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update(insert,UUID.randomUUID(),next.app(),next.op(),UUID.fromString(next.confirmed().confirmation()),"wrong-product")).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update(insert,UUID.randomUUID(),r.app(),r.op(),UUID.fromString(r.confirmed().confirmation()),active.productVersion())).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
}
