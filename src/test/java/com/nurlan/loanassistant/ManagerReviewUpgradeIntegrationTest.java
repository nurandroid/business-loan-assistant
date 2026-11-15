package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.nurlan.loanassistant.credit.*;
import java.util.*;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;

/** Real populated V8, V9 migration, shutdown and changed-product startup; no AI network. */
@Testcontainers
class ManagerReviewUpgradeIntegrationTest {
    static final List<com.fasterxml.jackson.databind.node.ObjectNode> CAPTURES=new java.util.concurrent.CopyOnWriteArrayList<>();
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    ConfigurableApplicationContext start(String... extra) {
        var args=new ArrayList<>(List.of("--server.port=0","--loan.ai.mode=DEMO",
                "--spring.datasource.url="+DB.getJdbcUrl(),"--spring.datasource.username="+DB.getUsername(),"--spring.datasource.password="+DB.getPassword()));
        args.addAll(List.of(extra));
        return new SpringApplicationBuilder(BusinessLoanAssistantApplication.class,AnalysisProductRestartIntegrationTest.Fake.class).run(args.toArray(String[]::new));
    }
    AnalysisHttpIntegrationTest helper(ConfigurableApplicationContext ctx) {
        var h=new AnalysisHttpIntegrationTest() {
            @Override java.net.http.HttpResponse<String> send(String method,String path,String body,String key)throws Exception {
                var r=super.send(method,path,body,key);FactAttemptHttpIntegrationTest.capture(ManagerReviewUpgradeIntegrationTest.CAPTURES,method,path,r);return r;
            }
        };
        h.port=((ServletWebServerApplicationContext)ctx).getWebServer().getPort();h.active=ctx.getBean(LoanTerms.class);return h;
    }
    @AfterAll static void captures()throws Exception {
        assertThat(CAPTURES).isNotEmpty();
        AnalysisHttpIntegrationTest.JSON.writerWithDefaultPrettyPrinter().writeValue(java.nio.file.Path.of("target/http-manager-upgrade-samples.json").toFile(),CAPTURES);
    }
    Map<String,List<Map<String,Object>>> preserved(JdbcTemplate jdbc) {
        var tables=new TreeMap<String,List<Map<String,Object>>>();
        for(String table:List.of("application_drafts","application_versions","application_creation_keys","fact_attempts","fact_questions","fact_answers","fact_advance_keys","fact_confirmations","ai_extractions","ai_budget","analysis_http_results","loan_product_versions"))
            tables.put(table,jdbc.queryForList("SELECT * FROM "+table));
        // V10 adds a nullable link; compare every pre-existing column unchanged.
        tables.get("fact_confirmations").forEach(row->row.remove("supersedes_confirmation_id"));
        return tables;
    }
    @Test void populatedV8MigrationRestartExactReplayAndIndependentReports()throws Exception {
        AnalysisHttpIntegrationTest.Confirmed c;String analysisRequest,analysisKey=AnalysisHttpIntegrationTest.key(),analysisBody,analysisLocation,path;
        Map<String,List<Map<String,Object>>> before;
        try(var ctx=start("--spring.flyway.target=8")) {
            var h=helper(ctx);c=h.confirmed();analysisRequest=h.request(c);var r=h.send("POST",c.app()+"/analyses",analysisRequest,analysisKey);
            assertThat(r.statusCode()).as(r.body()).isEqualTo(201);analysisBody=r.body();analysisLocation=r.headers().firstValue("location").orElseThrow();
            path="/api/manager/applications/"+h.body(r).path("applicationId").asText()+"/reviews/"+h.body(r).path("operationId").asText();
            before=preserved(ctx.getBean(JdbcTemplate.class));
        }
        String key=AnalysisHttpIntegrationTest.key(),take,location;
        try(var ctx=start()) {
            var h=helper(ctx);assertThat(preserved(ctx.getBean(JdbcTemplate.class))).isEqualTo(before);
            assertThat(h.body(h.send("GET","/api/manager/reviews",null,null))).hasSize(1);
            var materials=h.body(h.send("GET",path,null,null));assertThat(materials.path("reviewStatus").asText()).isEqualTo("NEW");assertThat(materials.path("actions")).isEmpty();
            assertThat(h.send("POST",c.app()+"/analyses",analysisRequest,analysisKey).body()).isEqualTo(analysisBody);
            var r=h.send("POST",path+"/take","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\"}",key);
            assertThat(r.statusCode()).as(r.body()).isEqualTo(201);take=r.body();location=r.headers().firstValue("location").orElseThrow();
        }
        try(var ctx=start("--loan.product.version=manager-demo-v2","--loan.product.annual-rate-percent=12")) {
            var h=helper(ctx);var materials=h.body(h.send("GET",path,null,null));
            assertThat(materials.path("analysis")).isEqualTo(h.JSON.readTree(analysisBody));
            assertThat(materials.path("reviewStatus").asText()).isEqualTo("IN_PROGRESS");
            assertThat(h.send("GET",analysisLocation,null,null).body()).isEqualTo(analysisBody);
            var second=h.send("POST",c.app()+"/analyses",h.request(c),AnalysisHttpIntegrationTest.key());assertThat(second.statusCode()).isEqualTo(201);
            String nextPath="/api/manager/applications/"+h.body(second).path("applicationId").asText()+"/reviews/"+h.body(second).path("operationId").asText();
            assertThat(h.body(h.send("GET",nextPath,null,null)).path("reviewStatus").asText()).isEqualTo("NEW");
            var list=h.body(h.send("GET","/api/manager/reviews",null,null));assertThat(list).hasSize(2);
            assertThat(java.util.stream.StreamSupport.stream(list.spliterator(),false).map(r->r.path("productVersion").asText()).toList()).containsExactly("working-capital-demo-v1","manager-demo-v2");
            // Active product change does not prevent closing the old saved report.
            assertThat(h.send("POST",path+"/close","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"IN_PROGRESS\",\"comment\":\"finished\"}",AnalysisHttpIntegrationTest.key()).statusCode()).isEqualTo(201);
            var edit=FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion",1).put("industry","After restart");
            assertThat(h.send("PUT",c.app(),edit.toString(),AnalysisHttpIntegrationTest.key()).statusCode()).isEqualTo(200);
            var replay=h.send("POST",path+"/take","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\",\"comment\":null}",key);
            assertThat(replay.statusCode()).isEqualTo(201);assertThat(replay.body()).isEqualTo(take);assertThat(replay.headers().firstValue("location")).contains(location);
            assertThat(h.send("GET",location,null,null).body()).isEqualTo(take);
            assertThat(h.body(h.send("GET","/api/manager/reviews",null,null))).isEmpty();
            assertThat(h.body(h.send("GET","/api/manager/reviews?scope=all",null,null))).hasSize(2);
        }
        try(var ctx=start("--loan.product.version=manager-demo-v2","--loan.product.annual-rate-percent=12")) {
            var h=helper(ctx);assertThat(h.send("GET",location,null,null).body()).isEqualTo(take);
            assertThat(h.send("POST",path+"/take","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\"}",key).body()).isEqualTo(take);
        }
    }
}
