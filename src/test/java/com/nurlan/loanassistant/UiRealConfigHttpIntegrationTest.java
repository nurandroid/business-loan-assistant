package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nurlan.loanassistant.ai.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;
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

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="loan.ai.mode=REAL")
@Testcontainers
class UiRealConfigHttpIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",DB::getJdbcUrl);p.add("spring.datasource.username",DB::getUsername);p.add("spring.datasource.password",DB::getPassword);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean MonthlyRevenueExtractor monthly;
    @MockitoBean FactDialogueAdapter dialogue;
    @MockitoBean AnalysisAdapter analysis;
    @Test void actualRealModeDoesNotUseProductNameOrCallProvider()throws Exception {
        var before=jdbc.queryForList("SELECT * FROM ai_budget");
        var r=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/ui/config")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(200);assertThat(r.body()).isEqualTo("{\"aiMode\":\"REAL\"}");
        assertThat(jdbc.queryForList("SELECT * FROM ai_budget")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class)).isZero();
        verifyNoInteractions(monthly,dialogue,analysis);
        var captures=new java.util.ArrayList<com.fasterxml.jackson.databind.node.ObjectNode>();
        FactAttemptHttpIntegrationTest.capture(captures,"GET","/api/ui/config",r);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-ui-real-samples.json").toFile(),captures);
    }
}
