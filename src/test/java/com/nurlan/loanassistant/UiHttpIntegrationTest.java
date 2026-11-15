package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nurlan.loanassistant.ai.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="loan.ai.mode=DEMO")
@Testcontainers
class UiHttpIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",DB::getJdbcUrl);p.add("spring.datasource.username",DB::getUsername);p.add("spring.datasource.password",DB::getPassword);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean MonthlyRevenueExtractor monthly;
    @MockitoBean FactDialogueAdapter dialogue;
    @MockitoBean AnalysisAdapter analysis;
    @Test void configAndSameOriginAssetsAreReadOnly() throws Exception {
        var client=HttpClient.newHttpClient();var json=new ObjectMapper();
        var budget=jdbc.queryForList("SELECT * FROM ai_budget");
        var samples=new java.util.ArrayList<com.fasterxml.jackson.databind.node.ObjectNode>();
        for(int i=0;i<2;i++) {
            var r=client.send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/ui/config")).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(r.statusCode()).isEqualTo(200);assertThat(json.readTree(r.body())).isEqualTo(json.readTree("{\"aiMode\":\"DEMO\"}"));
            FactAttemptHttpIntegrationTest.capture(samples,"GET","/api/ui/config",r);
        }
        for(String path:List.of("/","/styles.css","/js/app.js","/js/api.js","/js/commands.js","/js/entrepreneur.js","/js/manager.js","/js/view.js","/js/drafts.js","/vendor/lossless-json-4.3.3.js")) {
            var r=client.send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+path)).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(r.statusCode()).as(path).isEqualTo(200);assertThat(r.body()).isNotBlank();
            assertThat(r.headers().firstValue("content-type").orElseThrow()).contains(path.equals("/")?"text/html":path.endsWith(".css")?"text/css":"javascript");
        }
        assertThat(jdbc.queryForList("SELECT * FROM ai_budget")).isEqualTo(budget);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class)).isZero();
        verifyNoInteractions(monthly,dialogue,analysis);
        json.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-ui-demo-samples.json").toFile(),samples);
        var bytes=Files.readAllBytes(Path.of("src/main/resources/static/vendor/lossless-json-4.3.3.js"));
        assertThat(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))).isEqualTo("ff89cdbb0182046faeca33e210c86a07e593a6c36c857cc56d99c634ae839132");
    }
}
