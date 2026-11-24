package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.ai.*;
import java.util.*;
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
class FactCorrectionDemoIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){p.add("spring.datasource.url",DB::getJdbcUrl);p.add("spring.datasource.username",DB::getUsername);p.add("spring.datasource.password",DB::getPassword);}
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired AnalysisAdapter adapter;
    static String key(){return UUID.randomUUID().toString();}
    @Test void previewUsesAuthoritativeMatcherWithoutWritesAndUnsupportedCorrectionStillReplaces()throws Exception {
        assertThat(adapter).isInstanceOf(DemoAnalysisAdapter.class);
        var h=new FactDialogueHttpIntegrationTest(){
            @Override java.net.http.HttpResponse<String> send(String method,String path,String body,String key)throws Exception {
                var r=super.send(method,path,body,key);FactAttemptHttpIntegrationTest.capture(FactCorrectionHttpIntegrationTest.CORRECTIONS,method,path,r);return r;
            }
        };h.port=port;
        com.fasterxml.jackson.databind.JsonNode fixture;
        try(var in=getClass().getResourceAsStream("/ai/credit-analysis-demo-v1.json")){var fixtures=FactDialogueHttpIntegrationTest.JSON.readTree(in);fixture=null;for(var f:fixtures)if(f.path("name").asText().equals("task019-dialogue-edited"))fixture=f;assertThat(fixture).isNotNull();}
        String app=h.send("POST","/api/applications",fixture.path("application").toString(),key()).headers().firstValue("location").orElseThrow();
        String attempt=h.send("POST",app+"/fact-attempts","{\"dataVersion\":1}",key()).headers().firstValue("location").orElseThrow();
        var question=h.body(h.advance(attempt,key()));h.success(h.send("POST",attempt+"/answers",h.answer(question,DemoFactDialogueAdapter.ANSWER),key()));
        var summary=h.body(h.advance(attempt,key()));ObjectNode facts=summary.path("facts").deepCopy();
        fixture.path("facts").fields().forEachRemaining(e->{ObjectNode f=(ObjectNode)facts.path(e.getKey());e.getValue().fields().forEachRemaining(v->f.set(v.getKey(),v.getValue()));});
        ((ObjectNode)facts.path("monthlyRevenue")).put("value",1500001);
        var initial=FactDialogueHttpIntegrationTest.JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts);
        var root=h.send("POST",attempt+"/confirmations",initial.toString(),key());h.success(root);var c=h.body(root);String path=root.headers().firstValue("location").orElseThrow()+"/corrections";
        ObjectNode request=FactDialogueHttpIntegrationTest.JSON.createObjectNode().put("expectedDataVersion",1).set("facts",c.path("facts").deepCopy());((ObjectNode)request.path("facts").path("monthlyRevenue")).put("value",1500000);
        var before=new TreeMap<String,List<Map<String,Object>>>();for(String table:List.of("fact_confirmations","ai_extractions","ai_budget","fact_attempts"))before.put(table,jdbc.queryForList("SELECT * FROM "+table));
        for(int i=0;i<2;i++){var preview=h.send("POST",path+"/preview",request.toString(),null);assertThat(preview.statusCode()).as(preview.body()).isEqualTo(200);assertThat(h.body(preview).path("analysisCapability").path("supported").asBoolean()).isTrue();}
        for(String table:before.keySet())assertThat(jdbc.queryForList("SELECT * FROM "+table)).isEqualTo(before.get(table));
        var supported=h.send("POST",path,request.toString(),key());h.success(supported);var next=h.body(supported);
        String analysisRequest="{\"expectedDataVersion\":1,\"confirmationId\":\""+next.path("confirmationId").asText()+"\",\"expectedProductVersion\":\"working-capital-demo-v1\"}";
        var result=h.send("POST",app+"/analyses",analysisRequest,key());h.success(result);assertThat(h.body(result).path("status").asText()).isEqualTo("SUCCEEDED");
        // DEMO analysis keeps historical v1 metadata (TASK-026-FIX-1 changes only new REAL operations).
        assertThat(h.body(result).path("metadata").path("schemaVersion").asText()).isEqualTo("v1");
        assertThat(h.body(result).path("metadata").path("instructionVersion").asText()).isEqualTo("v1");
        request.set("facts",next.path("facts").deepCopy());((ObjectNode)request.path("facts").path("monthlyRevenue")).put("value",1500002);path=supported.headers().firstValue("location").orElseThrow()+"/corrections";
        var preview=h.body(h.send("POST",path+"/preview",request.toString(),null));assertThat(preview.path("analysisCapability").path("supported").asBoolean()).isFalse();
        assertThat(preview.path("analysisCapability").path("reason").asText()).isEqualTo("DEMO_UNSUPPORTED_INPUT");
        var unsupported=h.send("POST",path,request.toString(),key());h.success(unsupported);var changed=h.body(unsupported);int count=jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class);
        var launch=h.send("POST",app+"/analyses",analysisRequest.replace(next.path("confirmationId").asText(),changed.path("confirmationId").asText()),key());
        assertThat(launch.statusCode()).as(launch.body()).isEqualTo(409);assertThat(h.body(launch).path("code").asText()).isEqualTo("DEMO_UNSUPPORTED_INPUT");assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class)).isEqualTo(count);
        var context=h.body(h.send("GET",attempt+"/confirmations",null,null));assertThat(context.path("currentConfirmationId")).isEqualTo(changed.path("confirmationId"));assertThat(context.path("nodes").get(2).path("analyses")).isEmpty();
        var materials=h.body(h.send("GET","/api/manager/applications/"+app.substring(app.lastIndexOf('/')+1)+"/reviews/"+h.body(result).path("operationId").asText(),null,null));assertThat(materials.path("eligibility").path("closeAvailable").asBoolean()).isFalse();
    }
    FactDialogueHttpIntegrationTest harness() {
        var h=new FactDialogueHttpIntegrationTest(){
            @Override java.net.http.HttpResponse<String> send(String method,String path,String body,String key)throws Exception {
                var r=super.send(method,path,body,key);FactAttemptHttpIntegrationTest.capture(FactCorrectionHttpIntegrationTest.CORRECTIONS,method,path,r);return r;
            }
        };h.port=port;return h;
    }
    String tableSnapshot() {
        var all=new TreeMap<String,List<Map<String,Object>>>();
        for(String table:List.of("application_drafts","fact_attempts","fact_answers","fact_confirmations","ai_extractions","ai_budget","manager_actions"))all.put(table,jdbc.queryForList("SELECT * FROM "+table));
        return all.toString();
    }
    ObjectNode payment(com.fasterxml.jackson.databind.JsonNode confirmedFacts,int amount) {
        ObjectNode facts=confirmedFacts.deepCopy();((ObjectNode)facts.path("existingObligationPayments")).put("state","KNOWN").put("value",amount).put("period","MONTH");
        return FactDialogueHttpIntegrationTest.JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts);
    }
    int analysisRows() {return jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE purpose='CREDIT_ANALYSIS'",Integer.class);}
    /** The whole workshop story through real HTTP services, PostgreSQL and the real DEMO adapters. */
    record Story(String app,String attempt,String root,String first,String unsupportedNode,String finalNode,String second) {}
    Story workshopStory(String firstAnswer)throws Exception {
        var h=harness();var J=FactDialogueHttpIntegrationTest.JSON;
        com.fasterxml.jackson.databind.JsonNode fixture=null;
        try(var in=getClass().getResourceAsStream("/ai/credit-analysis-demo-v1.json")){for(var f:J.readTree(in))if(f.path("name").asText().equals("task023-workshop-known-payment-50000"))fixture=f;}
        assertThat(fixture).isNotNull();
        int analysesBefore=analysisRows();
        String app=h.send("POST","/api/applications",fixture.path("application").toString(),key()).headers().firstValue("location").orElseThrow();
        String appId=app.substring(app.lastIndexOf('/')+1);
        String attempt=h.send("POST",app+"/fact-attempts","{\"dataVersion\":1}",key()).headers().firstValue("location").orElseThrow();
        var question=h.body(h.advance(attempt,key()));
        assertThat(question.path("state").asText()).isEqualTo("AWAITING_ANSWER");
        assertThat(question.path("dialogue").get(0).path("question").path("text").asText()).contains("действующие кредиты или другие регулярные платежи по обязательствам");
        h.success(h.send("POST",attempt+"/answers",h.answer(question,firstAnswer),key()));
        var afterAnswer=h.body(h.send("GET",attempt,null,null));assertThat(afterAnswer.path("completedRounds").asInt()).isEqualTo(1);assertThat(afterAnswer.path("processedRounds").asInt()).isZero();
        var summary=h.body(h.advance(attempt,key()));
        assertThat(summary.path("state").asText()).isEqualTo("SUMMARY_READY");assertThat(summary.path("dialogue")).hasSize(1);
        assertThat(summary.path("dialogue").get(0).path("answer").path("text").asText()).isEqualTo(firstAnswer);
        var payments=summary.path("facts").path("existingObligationPayments");
        assertThat(payments.path("state").asText()).isEqualTo("UNKNOWN");assertThat(payments.path("value").isNull()).isTrue();assertThat(payments.path("period").isNull()).isTrue();
        var rootResponse=h.send("POST",attempt+"/confirmations",J.createObjectNode().put("expectedDataVersion",1).set("facts",summary.path("facts").deepCopy()).toString(),key());h.success(rootResponse);
        var root=h.body(rootResponse);String rootId=root.path("confirmationId").asText();String rootBytes=rootResponse.body();
        assertThat(root.path("facts").path("existingObligationPayments").path("state").asText()).isEqualTo("UNKNOWN");assertThat(root.path("facts").path("existingObligationPayments").path("value").isNull()).isTrue();
        assertThat(analysisRows()).isEqualTo(analysesBefore); // confirmation starts no analysis
        String analysisBody="{\"expectedDataVersion\":1,\"confirmationId\":\"%s\",\"expectedProductVersion\":\"working-capital-demo-v1\"}";
        var firstAnalysis=h.send("POST",app+"/analyses",analysisBody.formatted(rootId),key());h.success(firstAnalysis);var first=h.body(firstAnalysis);
        assertThat(first.path("status").asText()).isEqualTo("SUCCEEDED");assertThat(first.path("report").path("verdict").asText()).isEqualTo("INSUFFICIENT_INFORMATION");
        assertThat(first.path("report").path("missingInformation").get(0).path("inputRefs").get(0).asText()).isEqualTo("/confirmation/facts/existingObligationPayments");
        String review1="/api/manager/applications/"+appId+"/reviews/"+first.path("operationId").asText();
        var m1=h.body(h.send("GET",review1,null,null));assertThat(m1.path("eligibility").path("takeAvailable").asBoolean()).isTrue();assertThat(m1.path("eligibility").path("closeAvailable").asBoolean()).isTrue();
        // the manager may review the first INSUFFICIENT_INFORMATION result before any correction
        h.success(h.send("POST",review1+"/take","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\",\"comment\":\"Первичное рассмотрение до исправления.\"}",key()));
        String firstBytes=h.send("GET",app+"/analyses/"+first.path("operationId").asText(),null,null).body();
        String corrections=attempt+"/confirmations/%s/corrections";
        // unsupported 30000: the preview writes nothing, no analysis can start, the correction itself is saved
        var base=payment(root.path("facts"),30000);
        String snapshot=tableSnapshot();
        var preview30=h.body(h.send("POST",corrections.formatted(rootId)+"/preview",base.toString(),null));
        assertThat(preview30.path("hasChanges").asBoolean()).isTrue();assertThat(preview30.path("analysisCapability").path("supported").asBoolean()).isFalse();assertThat(preview30.path("analysisCapability").path("reason").asText()).isEqualTo("DEMO_UNSUPPORTED_INPUT");
        assertThat(tableSnapshot()).isEqualTo(snapshot);
        var c30=h.send("POST",corrections.formatted(rootId),base.toString(),key());h.success(c30);var node30=h.body(c30);String id30=node30.path("confirmationId").asText();
        assertThat(node30.path("facts").path("existingObligationPayments").path("value").decimalValue()).isEqualByComparingTo("30000");
        int rows=jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class);
        var rejected=h.send("POST",app+"/analyses",analysisBody.formatted(id30),key());
        assertThat(rejected.statusCode()).isEqualTo(409);assertThat(h.body(rejected).path("code").asText()).isEqualTo("DEMO_UNSUPPORTED_INPUT");assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class)).isEqualTo(rows);
        // old actions are blocked immediately after the replacing confirmation, before any new analysis exists
        var m1after=h.body(h.send("GET",review1,null,null));assertThat(m1after.path("eligibility").path("confirmationSuperseded").asBoolean()).isTrue();
        assertThat(m1after.path("eligibility").path("closeAvailable").asBoolean()).isFalse();assertThat(m1after.path("reviewStatus").asText()).isEqualTo("IN_PROGRESS");
        var blocked=h.send("POST",review1+"/close","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"IN_PROGRESS\",\"comment\":\"Поздно\"}",key());
        assertThat(blocked.statusCode()).isEqualTo(409);assertThat(h.body(blocked).path("code").asText()).isEqualTo("CONFIRMATION_SUPERSEDED");
        var context30=h.body(h.send("GET",attempt+"/confirmations",null,null));assertThat(context30.path("currentConfirmationId").asText()).isEqualTo(id30);assertThat(context30.path("nodes").get(1).path("analyses")).isEmpty();
        // 50000 from the unsupported node: supported preview, saved correction, separate new analysis
        var fix=payment(node30.path("facts"),50000);
        var preview50=h.body(h.send("POST",corrections.formatted(id30)+"/preview",fix.toString(),null));assertThat(preview50.path("analysisCapability").path("supported").asBoolean()).isTrue();
        var c50=h.send("POST",corrections.formatted(id30),fix.toString(),key());h.success(c50);var node50=h.body(c50);String id50=node50.path("confirmationId").asText();
        var obligations=node50.path("facts").path("existingObligationPayments");assertThat(obligations.path("value").decimalValue()).isEqualByComparingTo("50000");assertThat(obligations.path("period").asText()).isEqualTo("MONTH");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class)).isEqualTo(rows); // a correction starts no analysis
        var secondAnalysis=h.send("POST",app+"/analyses",analysisBody.formatted(id50),key());h.success(secondAnalysis);var second=h.body(secondAnalysis);
        assertThat(second.path("status").asText()).isEqualTo("SUCCEEDED");assertThat(second.path("report").path("verdict").asText()).isEqualTo("RECOMMEND_FOR_REVIEW");
        assertThat(second.path("operationId").asText()).isNotEqualTo(first.path("operationId").asText());assertThat(second.path("report").path("riskFactors").get(0).path("text").asText()).contains("50000 RUB в месяц");
        // history is preserved byte for byte
        assertThat(h.send("GET",app+"/analyses/"+first.path("operationId").asText(),null,null).body()).isEqualTo(firstBytes);
        assertThat(h.send("GET",attempt+"/confirmations/"+rootId,null,null).body()).isEqualTo(rootBytes);
        var chain=h.body(h.send("GET",attempt+"/confirmations",null,null));assertThat(chain.path("nodes")).hasSize(3);assertThat(chain.path("rootConfirmationId").asText()).isEqualTo(rootId);assertThat(chain.path("currentConfirmationId").asText()).isEqualTo(id50);
        // the manager reviews the new materials; the conclusion belongs to this review only
        String review2="/api/manager/applications/"+appId+"/reviews/"+second.path("operationId").asText();
        var m2=h.body(h.send("GET",review2,null,null));assertThat(m2.path("eligibility").path("closeAvailable").asBoolean()).isTrue();assertThat(m2.path("reviewStatus").asText()).isEqualTo("NEW");
        h.success(h.send("POST",review2+"/close","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\",\"comment\":\"Материалы с платежом 50000 рассмотрены.\"}",key()));
        var closed=h.body(h.send("GET",review2,null,null));assertThat(closed.path("reviewStatus").asText()).isEqualTo("CLOSED");assertThat(closed.path("actions").get(0).path("comment").asText()).isEqualTo("Материалы с платежом 50000 рассмотрены.");
        var untouched=h.body(h.send("GET",review1,null,null));assertThat(untouched.path("reviewStatus").asText()).isEqualTo("IN_PROGRESS");assertThat(untouched.path("actions")).hasSize(1);assertThat(untouched.path("actions").get(0).path("comment").asText()).isEqualTo("Первичное рассмотрение до исправления.");
        return new Story(appId,attempt,rootId,first.path("operationId").asText(),id30,id50,second.path("operationId").asText());
    }
    @Test void workshopStoryUnknownThenUnsupportedThenSupportedCorrectionRunsTwiceIndependently()throws Exception {
        var one=workshopStory("Не знаю.");
        var two=workshopStory("Не знаю"); // the dot-less form is accepted for this scenario only; the original text is preserved
        assertThat(Set.of(one.app(),two.app())).hasSize(2);assertThat(Set.of(one.attempt(),two.attempt())).hasSize(2);assertThat(Set.of(one.first(),two.first(),one.second(),two.second())).hasSize(4);
        // the bakery keeps selecting its own dialogue after the workshop ran: no state leaks between scenarios
        var h=harness();
        String app=h.send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft().put("requestedAmount",600000).put("termMonths",12).put("businessDescription",DemoFactDialogueAdapter.INCOMPLETE).toString(),key()).headers().firstValue("location").orElseThrow();
        String attempt=h.send("POST",app+"/fact-attempts","{\"dataVersion\":1}",key()).headers().firstValue("location").orElseThrow();
        var q=h.body(h.advance(attempt,key()));assertThat(q.path("dialogue").get(0).path("question").path("text").asText()).isEqualTo("Из какого источника вы планируете погашать новый кредит?");
        h.success(h.send("POST",attempt+"/answers",h.answer(q,"Не знаю."),key()));
        var failed=h.body(h.advance(attempt,key()));assertThat(failed.path("processedRounds").asInt()).isZero();assertThat(failed.path("operations").get(failed.path("operations").size()-1).path("status").asText()).isEqualTo("FAILED");
    }
    @AfterAll static void captures()throws Exception {FactDialogueHttpIntegrationTest.JSON.writerWithDefaultPrettyPrinter().writeValue(java.nio.file.Path.of("target/http-fact-correction-samples.json").toFile(),FactCorrectionHttpIntegrationTest.CORRECTIONS);}
}
