package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.ai.DemoFactDialogueAdapter;
import java.net.*;
import java.net.http.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="loan.ai.mode=DEMO")
@Testcontainers
class FactDialogueHttpIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",DB::getJdbcUrl);p.add("spring.datasource.username",DB::getUsername);p.add("spring.datasource.password",DB::getPassword);
    }
    static final ObjectMapper JSON=new ObjectMapper().enable(com.fasterxml.jackson.core.JsonGenerator.Feature.ESCAPE_NON_ASCII);
    static final List<ObjectNode> SAMPLES=new CopyOnWriteArrayList<>();
    @AfterAll static void captures() throws Exception {JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-fact-dialogue-samples.json").toFile(),SAMPLES);}
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    final HttpClient http=HttpClient.newHttpClient();
    static String key(){return UUID.randomUUID().toString();}
    HttpResponse<String> send(String method,String path,String payload,String key) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path));
        if(payload!=null)b.header("Content-Type","application/json");if(key!=null)b.header("Idempotency-Key",key);
        var r=http.send(b.method(method,payload==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(payload)).build(),HttpResponse.BodyHandlers.ofString());
        FactAttemptHttpIntegrationTest.capture(SAMPLES,method,path,r);return r;
    }
    JsonNode body(HttpResponse<String> r)throws Exception{return JSON.readTree(r.body());}
    String attempt(String source)throws Exception {
        var a=send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft().put("businessDescription",source).toString(),key());
        assertThat(a.statusCode()).as(a.body()).isEqualTo(201);
        var t=send("POST",a.headers().firstValue("location").orElseThrow()+"/fact-attempts","{\"dataVersion\":1}",key());
        assertThat(t.statusCode()).as(t.body()).isEqualTo(201);return t.headers().firstValue("location").orElseThrow();
    }
    HttpResponse<String> advance(String p,String k)throws Exception{return send("POST",p+"/advance","{\"expectedDataVersion\":1}",k);}
    String answer(JsonNode a,String text)throws Exception {
        var q=a.path("dialogue").get(a.path("dialogue").size()-1).path("question");
        return JSON.writeValueAsString(JSON.createObjectNode().put("round",q.path("round").asInt()).put("questionId",q.path("questionId").asText()).put("answer",text));
    }
    void success(HttpResponse<String> r)throws Exception {assertThat(r.statusCode()).as(r.body()).isEqualTo(201);}
    @Test void completeAndAnswerCycleDurableHistoryAndReplay()throws Exception {
        var p=attempt(DemoFactDialogueAdapter.COMPLETE);var r=advance(p,key());success(r);assertThat(body(r).path("state").asText()).isEqualTo("SUMMARY_READY");
        p=attempt(DemoFactDialogueAdapter.INCOMPLETE);String k=key();var first=advance(p,k);success(first);
        assertThat(body(first).path("state").asText()).isEqualTo("AWAITING_ANSWER");
        String answerKey=key();String original="  "+DemoFactDialogueAdapter.ANSWER+"  ";
        var accepted=send("POST",p+"/answers",answer(body(first),original),answerKey);success(accepted);
        var retry=send("POST",p+"/answers",answer(body(first),DemoFactDialogueAdapter.ANSWER),answerKey);
        assertThat(retry.body()).isEqualTo(accepted.body());
        var done=advance(p,key());success(done);assertThat(body(done).path("state").asText()).isEqualTo("SUMMARY_READY");
        assertThat(body(done).path("processedRounds").asInt()).isEqualTo(1);
        assertThat(body(send("GET",p,null,null))).isEqualTo(body(done));
        assertThat(body(done).path("dialogue").get(0).path("answer").path("text").asText()).isEqualTo(original);
        assertThat(advance(p,k).body()).isEqualTo(first.body());
        assertThat(send("POST",p+"/answers",answer(body(first),DemoFactDialogueAdapter.ANSWER),answerKey).body()).isEqualTo(accepted.body());
    }
    /** Recorded dialogue instruction version of new operations: DEMO keeps v1, REAL (controlled stub) records the V12 contract's version (v5 since TASK-036). */
    String expectedInstructionVersion(){return "v1";}
    /** Recorded provider schema version of new operations: DEMO keeps v1, REAL on V12 records v2 (TASK-036). */
    String expectedSchemaVersion(){return "v1";}
    @Test void recordedAndReturnedInstructionVersionMatchesMode()throws Exception {
        var p=attempt(DemoFactDialogueAdapter.COMPLETE);var r=advance(p,key());success(r);
        var operation=body(r).path("operations").get(0);
        assertThat(operation.path("metadata").path("instructionVersion").asText()).isEqualTo(expectedInstructionVersion());
        assertThat(operation.path("metadata").path("schemaVersion").asText()).isEqualTo(expectedSchemaVersion());
        assertThat(jdbc.queryForObject("SELECT schema_version FROM ai_extractions WHERE operation_id=?::uuid",String.class,operation.path("operationId").asText())).isEqualTo(expectedSchemaVersion());
        assertThat(jdbc.queryForObject("SELECT instruction_version FROM ai_extractions WHERE operation_id=?::uuid",String.class,operation.path("operationId").asText())).isEqualTo(expectedInstructionVersion());
        assertThat(body(send("GET",p,null,null)).path("operations").get(0).path("metadata").path("instructionVersion").asText()).isEqualTo(expectedInstructionVersion());
    }
    @Test void conflictTopicAskedOnceThenSummary()throws Exception {
        var p=attempt(DemoFactDialogueAdapter.CONFLICT_SOURCE);var r=advance(p,key());success(r);
        for(int i=1;i<=4;i++) {
            var accepted=send("POST",p+"/answers",answer(body(r),i==3?DemoFactDialogueAdapter.THIRD_CONFLICT:"Не знаю."),key());success(accepted);
            assertThat(body(accepted).path("completedRounds").asInt()).isEqualTo(i);
            assertThat(body(accepted).path("processedRounds").asInt()).isEqualTo(i-1);
            r=advance(p,key());success(r);
            var attempt=body(r);var operationResult=attempt.path("operations").get(attempt.path("operations").size()-1).path("result");
            if(i<4) {
                assertThat(operationResult.path("question").path("text").asText())
                    .isEqualTo(attempt.path("dialogue").get(attempt.path("dialogue").size()-1).path("question").path("text").asText());
                assertThat(operationResult.path("sufficient").asBoolean()).isFalse();
            } else {
                assertThat(operationResult.path("question").isNull()).isTrue();
                assertThat(operationResult.path("sufficient").asBoolean()).isFalse();
            }
        }
        var a=body(r);assertThat(a.path("state").asText()).isEqualTo("SUMMARY_READY");assertThat(a.path("processedRounds").asInt()).isEqualTo(4);
        assertThat(a.path("dialogue")).hasSize(4);assertThat(a.path("operations")).hasSize(5);
        // Fixed priority, each canonical topic once; the exhausted UNKNOWN facts are retained, never turned into NONE.
        assertThat(jdbc.queryForList("SELECT topic FROM fact_questions WHERE attempt_id=?::uuid ORDER BY round",String.class,p.substring(p.lastIndexOf('/')+1)))
            .containsExactly("OPERATING_EXPENSES","EXISTING_OBLIGATION_PAYMENTS","REPAYMENT_SOURCE","MONTHLY_REVENUE");
        // Each answer responds to the topic asked: 1-2 «Не знаю.» (expenses, obligations), 3 the repayment source, 4 «Не знаю.» to the revenue conflict.
        assertThat(a.path("facts").path("operatingExpenses").path("state").asText()).isEqualTo("UNKNOWN");
        assertThat(a.path("facts").path("repaymentSource").path("state").asText()).isEqualTo("KNOWN");
        assertThat(a.path("facts").path("repaymentSource").path("value").asText()).isEqualTo("бизнес");
        assertThat(a.path("facts").path("existingObligationPayments").path("state").asText()).isEqualTo("UNKNOWN");
        assertThat(a.path("facts").path("monthlyRevenue").path("state").asText()).isEqualTo("CONFLICT");
        assertThat(a.path("facts").path("monthlyRevenue").path("candidates")).hasSize(2);
    }
    @Test void originalLengthUnicodeAndInvalidReplayBeforeKeyLookup()throws Exception {
        var p=attempt(DemoFactDialogueAdapter.INCOMPLETE);var r=advance(p,key());success(r);var a=body(r);String k=key();
        for(String invalid:List.of(" ".repeat(10000)+"a","   ","\u0000","\uD800","😀".repeat(5000)+"a")) {
            var bad=send("POST",p+"/answers",answer(a,invalid),k);assertThat(bad.statusCode()).as(bad.body()).isEqualTo(400);
            assertThat(body(bad).path("code").asText()).isEqualTo("VALIDATION_FAILED");
            assertThat(body(bad).path("fieldErrors").get(0).path("field").asText()).isEqualTo("answer");
            assertThat(body(send("GET",p,null,null))).isEqualTo(a);
        }
        var valid=send("POST",p+"/answers",answer(a,"😀".repeat(5000)),k);success(valid);
        assertThat(body(valid).path("completedRounds").asInt()).isEqualTo(1);
        var bad=send("POST",p+"/answers",answer(a," ".repeat(10000)+"a"),k);assertThat(bad.statusCode()).isEqualTo(400);
        var p2=attempt(DemoFactDialogueAdapter.INCOMPLETE);var q=advance(p2,key());
        success(send("POST",p2+"/answers",answer(body(q),"a".repeat(10000)),key()));
    }
    @Test void concurrentAnswersAcceptOnlyOne()throws Exception {
        var p=attempt(DemoFactDialogueAdapter.INCOMPLETE);var q=advance(p,key());String payload=answer(body(q),DemoFactDialogueAdapter.ANSWER);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var one=pool.submit(()->send("POST",p+"/answers",payload,key()));var two=pool.submit(()->send("POST",p+"/answers",payload,key()));
            assertThat(List.of(one.get().statusCode(),two.get().statusCode())).containsExactlyInAnyOrder(201,409);
        }
        assertThat(body(send("GET",p,null,null)).path("completedRounds").asInt()).isEqualTo(1);
    }
    @Test void strictRequestsNamespacesAndImmutableHistory()throws Exception {
        String p=attempt(DemoFactDialogueAdapter.INCOMPLETE),k=key();
        for(String invalid:List.of("{}","{\"expectedDataVersion\":1,\"extra\":1}","{\"expectedDataVersion\":1,\"expectedDataVersion\":1}","{\"expectedDataVersion\":\"1\"}"))
            assertThat(send("POST",p+"/advance",invalid,k).statusCode()).isEqualTo(400);
        var r=advance(p,k);success(r);
        assertThat(send("POST",p+"/advance","{\"expectedDataVersion\":0}",k).statusCode()).isEqualTo(400);
        assertThat(send("POST",p+"/advance","{\"expectedDataVersion\":2}",k).statusCode()).isEqualTo(409);
        String app=p.substring(0,p.indexOf("/fact-attempts"));
        success(send("POST",app+"/ai-extractions","{\"dataVersion\":1}",k));
        success(send("POST",app+"/fact-attempts","{\"dataVersion\":1}",k));
        success(send("POST",p+"/answers",answer(body(r),DemoFactDialogueAdapter.ANSWER),k));
        var finished=advance(p,key());success(finished);
        UUID id=UUID.fromString(p.substring(p.lastIndexOf('/')+1));
        assertThatThrownBy(()->jdbc.update("UPDATE fact_questions SET question='changed' WHERE attempt_id=?",id)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE fact_answers SET original_answer='changed' WHERE attempt_id=?",id)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE ai_extractions SET error_message='changed' WHERE attempt_id=?",id)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE fact_answer_results SET response_body='changed' WHERE attempt_id=?",id)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE fact_attempts SET processed_rounds=0 WHERE attempt_id=?",id)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        var noOp=FactAttemptHttpIntegrationTest.draft().put("businessDescription",DemoFactDialogueAdapter.INCOMPLETE).put("expectedDataVersion",1);
        assertThat(send("PUT",app,noOp.toString(),key()).statusCode()).isEqualTo(200);
        assertThat(send("GET",p,null,null).body()).isEqualTo(finished.body());
        assertThat(send("PUT",app,noOp.put("industry","Other").toString(),key()).statusCode()).isEqualTo(200);
        assertThat(body(send("GET",p,null,null)).path("state").asText()).isEqualTo("SUPERSEDED");
        assertThat(advance(p,k).body()).isEqualTo(r.body());
    }
}
