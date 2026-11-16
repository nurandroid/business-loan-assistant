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
        request.set("facts",next.path("facts").deepCopy());((ObjectNode)request.path("facts").path("monthlyRevenue")).put("value",1500002);path=supported.headers().firstValue("location").orElseThrow()+"/corrections";
        var preview=h.body(h.send("POST",path+"/preview",request.toString(),null));assertThat(preview.path("analysisCapability").path("supported").asBoolean()).isFalse();
        assertThat(preview.path("analysisCapability").path("reason").asText()).isEqualTo("DEMO_UNSUPPORTED_INPUT");
        var unsupported=h.send("POST",path,request.toString(),key());h.success(unsupported);var changed=h.body(unsupported);int count=jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class);
        var launch=h.send("POST",app+"/analyses",analysisRequest.replace(next.path("confirmationId").asText(),changed.path("confirmationId").asText()),key());
        assertThat(launch.statusCode()).as(launch.body()).isEqualTo(409);assertThat(h.body(launch).path("code").asText()).isEqualTo("DEMO_UNSUPPORTED_INPUT");assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class)).isEqualTo(count);
        var context=h.body(h.send("GET",attempt+"/confirmations",null,null));assertThat(context.path("currentConfirmationId")).isEqualTo(changed.path("confirmationId"));assertThat(context.path("nodes").get(2).path("analyses")).isEmpty();
        var materials=h.body(h.send("GET","/api/manager/applications/"+app.substring(app.lastIndexOf('/')+1)+"/reviews/"+h.body(result).path("operationId").asText(),null,null));assertThat(materials.path("eligibility").path("closeAvailable").asBoolean()).isFalse();
    }
    @AfterAll static void captures()throws Exception {FactDialogueHttpIntegrationTest.JSON.writerWithDefaultPrettyPrinter().writeValue(java.nio.file.Path.of("target/http-fact-correction-samples.json").toFile(),FactCorrectionHttpIntegrationTest.CORRECTIONS);}
}
