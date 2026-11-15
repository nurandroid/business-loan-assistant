package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.credit.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
class FactCorrectionUpgradeIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    ConfigurableApplicationContext start(String... extra) {
        var args=new ArrayList<>(List.of("--server.port=0","--loan.ai.mode=DEMO","--spring.datasource.url="+DB.getJdbcUrl(),"--spring.datasource.username="+DB.getUsername(),"--spring.datasource.password="+DB.getPassword()));
        args.addAll(List.of(extra));return new SpringApplicationBuilder(BusinessLoanAssistantApplication.class,AnalysisProductRestartIntegrationTest.Fake.class).run(args.toArray(String[]::new));
    }
    AnalysisHttpIntegrationTest helper(ConfigurableApplicationContext ctx) {
        var h=new AnalysisHttpIntegrationTest(){
            @Override java.net.http.HttpResponse<String> send(String method,String path,String body,String key)throws Exception {
                var r=super.send(method,path,body,key);FactAttemptHttpIntegrationTest.capture(FactCorrectionHttpIntegrationTest.CORRECTIONS,method,path,r);return r;
            }
        };h.port=((ServletWebServerApplicationContext)ctx).getWebServer().getPort();h.active=ctx.getBean(LoanTerms.class);return h;
    }
    Map<String,List<Map<String,Object>>> preserved(JdbcTemplate jdbc) {
        var result=new TreeMap<String,List<Map<String,Object>>>();
        for(String table:List.of("application_drafts","application_versions","fact_attempts","fact_questions","fact_answers","fact_confirmations","ai_extractions","analysis_http_results","manager_actions","manager_action_results","ai_budget")) {
            var rows=jdbc.queryForList("SELECT * FROM "+table);if(table.equals("fact_confirmations"))rows.forEach(r->r.remove("supersedes_confirmation_id"));result.put(table,rows);
        }return result;
    }
    @Test void populatedV9MigrationCorrectionAndRestartReplayAfterPutAndProductChange()throws Exception {
        AnalysisHttpIntegrationTest.Confirmed c;String rootBody,analysisBody,analysisRequest,analysisKey=AnalysisHttpIntegrationTest.key(),takeBody,takeLocation,takeKey=AnalysisHttpIntegrationTest.key(),review;
        Map<String,List<Map<String,Object>>> old;String primaryRequest,primaryKey;
        String takeRequest="{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\"}";
        try(var ctx=start("--spring.flyway.target=9")) {
            var h=helper(ctx);c=h.confirmed();rootBody=h.send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null).body();analysisRequest=h.request(c);
            var primary=ctx.getBean(JdbcTemplate.class).queryForMap("SELECT normalized_request,idempotency_key FROM fact_confirmations WHERE confirmation_id=?",UUID.fromString(c.confirmation()));primaryRequest=(String)primary.get("normalized_request");primaryKey=primary.get("idempotency_key").toString();
            var a=h.send("POST",c.app()+"/analyses",analysisRequest,analysisKey);assertThat(a.statusCode()).isEqualTo(201);analysisBody=a.body();
            review="/api/manager/applications/"+c.app().substring(c.app().lastIndexOf('/')+1)+"/reviews/"+h.body(a).path("operationId").asText();
            var take=h.send("POST",review+"/take",takeRequest,takeKey);assertThat(take.statusCode()).isEqualTo(201);takeBody=take.body();takeLocation=take.headers().firstValue("location").orElseThrow();
            old=preserved(ctx.getBean(JdbcTemplate.class));
        }
        String correctionRequest,correctionBody,correctionLocation,k=AnalysisHttpIntegrationTest.key(),path=c.attempt()+"/confirmations/"+c.confirmation()+"/corrections";
        try(var ctx=start()) {
            assertThat(preserved(ctx.getBean(JdbcTemplate.class))).isEqualTo(old);var h=helper(ctx);
            ObjectNode facts=h.body(h.send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null)).path("facts").deepCopy();((ObjectNode)facts.path("monthlyRevenue")).put("value",800000);
            correctionRequest=AnalysisHttpIntegrationTest.JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts).toString();
            var r=h.send("POST",path,correctionRequest,k);assertThat(r.statusCode()).as(r.body()).isEqualTo(201);correctionBody=r.body();correctionLocation=r.headers().firstValue("location").orElseThrow();
        }
        try(var ctx=start("--loan.product.version=correction-upgrade-v2","--loan.product.annual-rate-percent=12")) {
            var h=helper(ctx);var context=h.body(h.send("GET",c.attempt()+"/confirmations",null,null));assertThat(context.path("nodes")).hasSize(2);
            assertThat(context.path("nodes").get(1).path("analyses")).isEmpty();
            h.code(h.send("POST",c.app()+"/analyses",h.request(c),AnalysisHttpIntegrationTest.key()),409,"CONFIRMATION_SUPERSEDED");
            var edit=FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion",1).put("industry","Changed after correction");assertThat(h.send("PUT",c.app(),edit.toString(),AnalysisHttpIntegrationTest.key()).statusCode()).isEqualTo(200);
        }
        try(var ctx=start("--loan.product.version=correction-upgrade-v2","--loan.product.annual-rate-percent=12")) {
            var h=helper(ctx);var replay=h.send("POST",path,correctionRequest,k);assertThat(replay.statusCode()).isEqualTo(201);assertThat(replay.body()).isEqualTo(correctionBody);assertThat(replay.headers().firstValue("location").orElseThrow()).isEqualTo(correctionLocation);
            assertThat(h.send("GET",correctionLocation,null,null).body()).isEqualTo(correctionBody);assertThat(h.send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null).body()).isEqualTo(rootBody);
            assertThat(h.send("POST",c.app()+"/analyses",analysisRequest,analysisKey).body()).isEqualTo(analysisBody);
            assertThat(h.send("POST",c.attempt()+"/confirmations",primaryRequest,primaryKey).body()).isEqualTo(rootBody);
            var take=h.send("POST",review+"/take",takeRequest,takeKey);assertThat(take.body()).isEqualTo(takeBody);assertThat(take.headers().firstValue("location").orElseThrow()).isEqualTo(takeLocation);
        }
    }
    @org.junit.jupiter.api.AfterAll static void captures()throws Exception {
        AnalysisHttpIntegrationTest.JSON.writerWithDefaultPrettyPrinter().writeValue(java.nio.file.Path.of("target/http-fact-correction-samples.json").toFile(),FactCorrectionHttpIntegrationTest.CORRECTIONS);
    }
}
