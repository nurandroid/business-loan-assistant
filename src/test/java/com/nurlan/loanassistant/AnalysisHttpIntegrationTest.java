package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.ai.*;
import com.nurlan.loanassistant.credit.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"loan.ai.mode=REAL","loan.ai.api-key=fictional-analysis-test"})
@Testcontainers
class AnalysisHttpIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",DB::getJdbcUrl);p.add("spring.datasource.username",DB::getUsername);p.add("spring.datasource.password",DB::getPassword);
    }
    static final ObjectMapper JSON=new ObjectMapper();
    static final List<ObjectNode> CAPTURES=new CopyOnWriteArrayList<>();
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired AiExtractionRepository operations;
    @Autowired AnalysisFinalization finalization;
    @Autowired LoanProductRegistry registry;
    @Autowired LoanTerms active;
    @MockitoBean AnalysisAdapter adapter;
    @MockitoBean FactDialogueAdapter dialogue;
    @MockitoBean MonthlyRevenueExtractor monthly;
    final HttpClient client=HttpClient.newHttpClient();
    @BeforeEach void configure() {
        reset(adapter,dialogue,monthly);
        when(dialogue.process(any())).thenAnswer(a->new DemoFactDialogueAdapter().process(a.getArgument(0)));
        when(adapter.analyze(any())).thenAnswer(a->{StubSends.send(1,100L,200L);return new AnalysisResult(report(),usage(1,100L,200L));});
        when(monthly.extract(any())).thenReturn(new ExtractionResult(new java.math.BigDecimal("900000"),"Monthly revenue",usage(0,null,null)));
        jdbc.update("UPDATE ai_budget SET limit_usd=100 WHERE id=1");
    }
    static ExtractionMetadata usage(int sends,Long in,Long out) {return new ExtractionMetadata(OpenAiMonthlyRevenueExtractor.MODEL,"v1","v1",Duration.ofMillis(1),sends,in,out);}
    static AnalysisReport report() {return new AnalysisReport(AnalysisReport.Verdict.RECOMMEND_FOR_REVIEW,"Можно передать на рассмотрение.","Рекомендация по подтверждённым сведениям.",List.of(),List.of(),List.of(),List.of(),List.of(),List.of("Предварительная рекомендация, не решение банка. Достоверность внешне не проверена."));}
    static String key(){return UUID.randomUUID().toString();}
    record Confirmed(String app,String confirmation,String attempt) {}
    HttpResponse<String> send(String method,String path,String body,String key)throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path));if(body!=null)b.header("Content-Type","application/json");if(key!=null)b.header("Idempotency-Key",key);
        var r=client.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        FactAttemptHttpIntegrationTest.capture(CAPTURES,method,path,r);return r;
    }
    JsonNode body(HttpResponse<String> r)throws Exception{return JSON.readTree(r.body());}
    Confirmed confirmed()throws Exception {
        var created=send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft().put("requestedAmount",600000).put("termMonths",12).put("businessDescription",DemoFactDialogueAdapter.COMPLETE).toString(),key());
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);String app=created.headers().firstValue("location").orElseThrow();
        var attempt=send("POST",app+"/fact-attempts","{\"dataVersion\":1}",key());String p=attempt.headers().firstValue("location").orElseThrow();
        var summary=send("POST",p+"/advance","{\"expectedDataVersion\":1}",key());assertThat(summary.statusCode()).as(summary.body()).isEqualTo(201);
        ObjectNode facts=body(summary).path("facts").deepCopy();((ObjectNode)facts.path("monthlyRevenue")).put("value",700000);
        var request=JSON.createObjectNode().put("expectedDataVersion",1);request.set("facts",facts);
        var c=send("POST",p+"/confirmations",request.toString(),key());assertThat(c.statusCode()).as(c.body()).isEqualTo(201);
        return new Confirmed(app,body(c).path("confirmationId").asText(),p);
    }
    String request(Confirmed c){return JSON.createObjectNode().put("expectedDataVersion",1).put("confirmationId",c.confirmation()).put("expectedProductVersion",active.productVersion()).toString();}
    void code(HttpResponse<String> r,int status,String code)throws Exception {assertThat(r.statusCode()).as(r.body()).isEqualTo(status);assertThat(body(r).path("code").asText()).isEqualTo(code);}
    @AfterAll static void captures()throws Exception {JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-analysis-samples.json").toFile(),CAPTURES);}

    @Test void canonicalInputSavedPlanHistoryAndExactReplay()throws Exception {
        var c=confirmed();String k=key(),path=c.app()+"/analyses";var r=send("POST",path,request(c),k);
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);assertThat(body(r).path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(body(r).path("repaymentPlan").path("lastPayment").decimalValue()).isEqualByComparingTo("55007.96");
        var input=org.mockito.ArgumentCaptor.forClass(AnalysisInput.class);verify(adapter).analyze(input.capture());
        assertThat(input.getValue().confirmation().facts().path("monthlyRevenue").path("value").asInt()).isEqualTo(700000);
        assertThat(input.getValue().application().businessDescription()).contains("900000");
        assertThat(input.getValue().confirmation().facts().path("monthlyRevenue").path("candidates").toString()).contains("USER_EDIT");
        code(send("POST",path,request(c),key()),409,"ANALYSIS_ALREADY_COMPLETED");
        var edit=FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion",1).put("industry","New industry");
        assertThat(send("PUT",c.app(),edit.toString(),key()).statusCode()).isEqualTo(200);
        assertThat(send("POST",path,request(c),k).body()).isEqualTo(r.body());
        code(send("POST",path,request(c),key()),409,"DATA_VERSION_CONFLICT");
        assertThat(body(send("GET",path,null,null))).hasSize(1);
        assertThat(body(send("GET",r.headers().firstValue("location").orElseThrow(),null,null))).isEqualTo(body(r));
        verify(adapter,times(1)).analyze(any());
    }
    @Test void newRealOperationsCarryV2SchemaFromReservationThroughEveryTerminalPath()throws Exception {
        var seenWhileRunning=new CopyOnWriteArrayList<String>();
        when(adapter.analyze(any())).thenAnswer(a->{
            seenWhileRunning.add(jdbc.queryForObject("SELECT schema_version||'/'||instruction_version||'/'||accounting_status||'/'||status FROM ai_extractions WHERE purpose='CREDIT_ANALYSIS' AND status='RUNNING' ORDER BY created_at DESC LIMIT 1",String.class));
            StubSends.send(1,100L,200L);return new AnalysisResult(report(),usage(1,100L,200L));});
        var c=confirmed();String path=c.app()+"/analyses";
        var ok=send("POST",path,request(c),key());assertThat(body(ok).path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(seenWhileRunning).containsExactly("v2/v1/RESERVED/RUNNING");
        assertThat(body(ok).path("metadata").path("schemaVersion").asText()).isEqualTo("v2");
        assertThat(body(ok).path("metadata").path("instructionVersion").asText()).isEqualTo("v1");
        // Provider-error, configuration and unexpected-runtime terminal paths, even when the failure carries stale v1 usage metadata.
        // Accounting differs per case: a proven pre-send CONFIGURATION failure (sends=0, empty ledger) settles zero (TASK-024).
        var failures=List.<Throwable>of(new ExtractionException(ExtractionException.Kind.PROVIDER,usage(1,null,null)),
                new ExtractionException(ExtractionException.Kind.CONFIGURATION,usage(0,null,null)),new IllegalStateException("x"));
        var expectedAccounting=List.of("UNKNOWN","SETTLED","UNKNOWN");
        for(int i=0;i<failures.size();i++) {
            var failure=failures.get(i);
            var d=confirmed();doThrow((Throwable)failure).when(adapter).analyze(any());
            var failed=send("POST",d.app()+"/analyses",request(d),key());
            assertThat(body(failed).path("status").asText()).isEqualTo("FAILED");
            assertThat(body(failed).path("metadata").path("schemaVersion").asText()).isEqualTo("v2");
            assertThat(body(failed).path("metadata").path("instructionVersion").asText()).isEqualTo("v1");
            assertThat(body(failed).path("cost").path("accountingStatus").asText()).as("case "+i).isEqualTo(expectedAccounting.get(i));
            if(i==1) {
                assertThat(body(failed).path("metadata").path("sends").asInt()).isZero();
                assertThat(body(failed).path("cost").path("estimatedUsd").decimalValue()).isEqualByComparingTo("0");
            }
        }
        // Historical rows are not rewritten and other purposes keep their own versions. (The V12 fact dialogue has its own
        // provider schema v2 since TASK-036, a different contract from the analysis schema v2, so operations of an attempt are excluded.)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE purpose<>'CREDIT_ANALYSIS' AND attempt_id IS NULL AND schema_version='v2'",Integer.class)).isZero();
    }
    @Test void strictValidationBeforeReplayAndProductConflictsAndScopes()throws Exception {
        var c=confirmed();String path=c.app()+"/analyses",k=key();var r=send("POST",path,request(c),k);assertThat(r.statusCode()).isEqualTo(201);
        for(String raw:List.of("{}",request(c).replace("\"expectedDataVersion\":1","\"expectedDataVersion\":1,\"expectedDataVersion\":1"),request(c).replace("\"expectedDataVersion\":1","\"expectedDataVersion\":\"1\"")))code(send("POST",path,raw,k),400,"INVALID_REQUEST");
        code(send("POST",path,request(c).replace("working-capital-demo-v1"," bad"),k),400,"VALIDATION_FAILED");
        code(send("POST",path,request(c).replace("working-capital-demo-v1","future"),key()),409,"PRODUCT_VERSION_CONFLICT");
        code(send("POST",path,request(c).replace("working-capital-demo-v1","future"),k),409,"IDEMPOTENCY_KEY_CONFLICT");
        code(send("GET",path+"/"+UUID.randomUUID(),null,null),404,"ANALYSIS_NOT_FOUND");
        code(send("GET","/api/applications/"+UUID.randomUUID()+"/analyses",null,null),404,"APPLICATION_NOT_FOUND");
        var other=confirmed();code(send("POST",other.app()+"/analyses",request(c),key()),404,"FACT_CONFIRMATION_NOT_FOUND");
        code(send("GET","/api/applications/not-a-uuid/analyses",null,null),400,"INVALID_REQUEST");
    }
    @Test void failuresRetainPlanRetryAndUnknownAccounting()throws Exception {
        var c=confirmed();String path=c.app()+"/analyses";
        when(adapter.analyze(any())).thenThrow(new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,usage(2,100L,200L)));
        String k=key();var failed=send("POST",path,request(c),k);assertThat(body(failed).path("status").asText()).isEqualTo("FAILED");
        assertThat(body(failed).path("report").isNull()).isTrue();assertThat(body(failed).path("cost").path("accountingStatus").asText()).isEqualTo("UNKNOWN");
        assertThat(body(failed).path("cost").path("reservedUsd").decimalValue()).isEqualByComparingTo("0.894912");
        doReturn(new AnalysisResult(report(),usage(0,null,null))).when(adapter).analyze(any());
        var success=send("POST",path,request(c),key());assertThat(body(success).path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(body(success).path("repaymentPlan")).isEqualTo(body(failed).path("repaymentPlan"));
        assertThat(send("POST",path,request(c),k).body()).isEqualTo(failed.body());
    }
    @Test void runningMutexReadOnlyGetsExpirySeparateRecoveryAndLateCompletion()throws Exception {
        var c=confirmed();String path=c.app()+"/analyses",k=key();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(adapter.analyze(any())).thenAnswer(a->{entered.countDown();assertThat(release.await(20,TimeUnit.SECONDS)).isTrue();StubSends.send(1,100L,200L);return new AnalysisResult(report(),usage(1,100L,200L));});
        try(var pool=Executors.newSingleThreadExecutor()) {
            var future=pool.submit(()->send("POST",path,request(c),k));assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
            var running=send("POST",path,request(c),k);assertThat(running.statusCode()).isEqualTo(202);UUID id=UUID.fromString(body(running).path("operationId").asText());
            code(send("POST",c.app()+"/ai-extractions","{\"dataVersion\":1}",key()),409,"OPERATION_IN_PROGRESS");
            // Expire using a transaction-local test seam: disable guard only for controlled DB time setup.
            tx.executeWithoutResult(t->{jdbc.execute("ALTER TABLE ai_extractions DISABLE TRIGGER guard_ai_operation_history");jdbc.update("UPDATE ai_extractions SET created_at=clock_timestamp()-interval '61 seconds' WHERE operation_id=?",id);jdbc.execute("ALTER TABLE ai_extractions ENABLE TRIGGER guard_ai_operation_history");});
            assertThat(body(send("GET",running.headers().firstValue("location").orElseThrow(),null,null)).path("status").asText()).isEqualTo("RUNNING");
            // A stale new request fails after committing recovery of the old operation.
            code(send("POST",path,request(c).replace("\"expectedDataVersion\":1","\"expectedDataVersion\":2"),key()),409,"DATA_VERSION_CONFLICT");
            var expired=send("POST",path,request(c),k);assertThat(body(expired).path("error").path("code").asText()).isEqualTo("PROCESSING_INTERRUPTED");
            var plan=body(expired).path("repaymentPlan");
            var edit=FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion",1).put("industry","After recovery");
            assertThat(send("PUT",c.app(),edit.toString(),key()).statusCode()).isEqualTo(200);
            UUID appId=UUID.fromString(c.app().substring(c.app().lastIndexOf('/')+1)),newOp=UUID.randomUUID();
            tx.executeWithoutResult(t->{operations.lockApplication(appId);operations.lockBudget();operations.insert(newOp,appId,2,UUID.randomUUID(),"REAL",AiExtractionService.RESERVE_USD);});
            release.countDown();assertThat(future.get(10,TimeUnit.SECONDS).body()).isEqualTo(expired.body());
            assertThat(jdbc.queryForObject("SELECT ai_status FROM application_drafts WHERE id=?",String.class,appId)).isEqualTo("RUNNING");
            assertThat(jdbc.queryForObject("SELECT status FROM ai_extractions WHERE operation_id=?",String.class,newOp)).isEqualTo("RUNNING");
            assertThat(body(send("GET",expired.headers().firstValue("location").orElseThrow(),null,null)).path("repaymentPlan")).isEqualTo(plan);
        } finally {release.countDown();}
    }
    @Test void sharedMutexFromMonthlyAndFactAndAnalysisKeyNamespace()throws Exception {
        var c=confirmed();String path=c.app()+"/analyses",key=key();
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(monthly.extract(any())).thenAnswer(a->{entered.countDown();release.await(15,TimeUnit.SECONDS);return new ExtractionResult(new java.math.BigDecimal("900000"),"Monthly revenue",usage(0,null,null));});
        try(var pool=Executors.newSingleThreadExecutor()) {
            var call=pool.submit(()->send("POST",c.app()+"/ai-extractions","{\"dataVersion\":1}",key));
            assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
            try {code(send("POST",path,request(c),key),409,"OPERATION_IN_PROGRESS");}
            finally {release.countDown();}
            assertThat(call.get().statusCode()).isEqualTo(201);
        }
        // Same UUID belongs to an independent monthly namespace.
        assertThat(send("POST",path,request(c),key).statusCode()).isEqualTo(201);
        var second=confirmed();var attempt=send("POST",second.app()+"/fact-attempts","{\"dataVersion\":1}",key());String p=attempt.headers().firstValue("location").orElseThrow();
        var factEntered=new CountDownLatch(1);var factRelease=new CountDownLatch(1);
        doAnswer(a->{factEntered.countDown();factRelease.await(15,TimeUnit.SECONDS);return new DemoFactDialogueAdapter().process(a.getArgument(0));}).when(dialogue).process(any());
        try(var pool=Executors.newSingleThreadExecutor()) {
            var call=pool.submit(()->send("POST",p+"/advance","{\"expectedDataVersion\":1}",key()));
            assertThat(factEntered.await(10,TimeUnit.SECONDS)).isTrue();
            try {code(send("POST",second.app()+"/analyses",request(second),key()),409,"OPERATION_IN_PROGRESS");}
            finally {factRelease.countDown();}
            assertThat(call.get().statusCode()).isEqualTo(201);
        }
    }
    @Test void rollbackFinalizationKeepsReservationAndPlanUntilRecovery()throws Exception {
        var c=confirmed();String path=c.app()+"/analyses",k=key();
        jdbc.execute("CREATE FUNCTION test_reject_analysis_replay() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'test rollback'; END; $$");
        jdbc.execute("CREATE TRIGGER test_reject_analysis_replay BEFORE INSERT ON analysis_http_results FOR EACH ROW EXECUTE FUNCTION test_reject_analysis_replay()");
        try {code(send("POST",path,request(c),k),500,"INTERNAL_ERROR");}
        finally {jdbc.execute("DROP TRIGGER test_reject_analysis_replay ON analysis_http_results");jdbc.execute("DROP FUNCTION test_reject_analysis_replay()");}
        var running=send("POST",path,request(c),k);assertThat(running.statusCode()).isEqualTo(202);
        UUID id=UUID.fromString(body(running).path("operationId").asText());
        tx.executeWithoutResult(t->{jdbc.execute("ALTER TABLE ai_extractions DISABLE TRIGGER guard_ai_operation_history");jdbc.update("UPDATE ai_extractions SET created_at=clock_timestamp()-interval '61 seconds' WHERE operation_id=?",id);jdbc.execute("ALTER TABLE ai_extractions ENABLE TRIGGER guard_ai_operation_history");});
        var recovered=send("POST",path,request(c),k);assertThat(body(recovered).path("status").asText()).isEqualTo("FAILED");
        assertThat(body(recovered).path("repaymentPlan")).isEqualTo(body(running).path("repaymentPlan"));
        verify(adapter,times(1)).analyze(any());
    }
    @Test void budgetRejectionDoesNotOccupyKeyAndImmutableProductRegistration()throws Exception {
        var c=confirmed();String path=c.app()+"/analyses",k=key();jdbc.update("UPDATE ai_budget SET limit_usd=0 WHERE id=1");
        code(send("POST",path,request(c),k),409,"AI_BUDGET_EXCEEDED");assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE application_id=?::uuid AND purpose='CREDIT_ANALYSIS'",Integer.class,c.app().substring(c.app().lastIndexOf('/')+1))).isZero();
        jdbc.update("UPDATE ai_budget SET limit_usd=100 WHERE id=1");assertThat(send("POST",path,request(c),k).statusCode()).isEqualTo(201);
        registry.register(active);registry.register(active);
        assertThatThrownBy(()->registry.register(new LoanTerms(active.productVersion(),active.calculationVersion(),active.currency(),new java.math.BigDecimal("19"),active.repaymentType(),active.paymentFrequency(),active.minAmount(),active.maxAmount(),6,36))).isInstanceOf(IllegalStateException.class);
        var rows=jdbc.queryForList("SELECT * FROM loan_product_versions");var product=send("GET","/api/loan-product",null,null);assertThat(product.statusCode()).isEqualTo(200);assertThat(jdbc.queryForList("SELECT * FROM loan_product_versions")).isEqualTo(rows);
        assertThatThrownBy(()->jdbc.update("UPDATE ai_extractions SET repayment_plan='{}'::jsonb WHERE operation_id=?::uuid",body(send("POST",path,request(c),k)).path("operationId").asText())).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
}
