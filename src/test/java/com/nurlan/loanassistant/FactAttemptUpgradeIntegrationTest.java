package com.nurlan.loanassistant;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;
import java.util.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class FactAttemptUpgradeIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    static final List<ObjectNode> SAMPLES = new ArrayList<>();
    final HttpClient client = HttpClient.newHttpClient();
    int port;
    ConfigurableApplicationContext start(String... extra) {
        var args = new ArrayList<>(List.of("--server.port=0", "--loan.ai.mode=DEMO", "--loan.ai.api-key=fictional-task012-key",
                "--spring.datasource.url=" + DB.getJdbcUrl(), "--spring.datasource.username=" + DB.getUsername(),
                "--spring.datasource.password=" + DB.getPassword()));
        for (String arg : extra) {
            String prefix = arg.substring(0, arg.indexOf('=') + 1);
            args.removeIf(a -> a.startsWith(prefix));
            args.add(arg);
        }
        var builder = new SpringApplicationBuilder(BusinessLoanAssistantApplication.class);
        // These legacy contexts intentionally stop before the product table exists.
        if(args.stream().anyMatch(a -> a.startsWith("--spring.flyway.target=")))
            builder.initializers(ctx -> ((org.springframework.beans.factory.support.BeanDefinitionRegistry)ctx.getBeanFactory())
                .registerBeanDefinition("loanProductRegistration",org.springframework.beans.factory.support.BeanDefinitionBuilder
                    .genericBeanDefinition(org.springframework.beans.factory.SmartInitializingSingleton.class, () -> () -> {}).getBeanDefinition()));
        var ctx = builder.run(args.toArray(String[]::new));
        port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
        return ctx;
    }
    HttpResponse<String> send(String method, String path, String body, String key) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (body != null) b.header("Content-Type", "application/json");
        if (key != null) b.header("Idempotency-Key", key);
        var r = client.send(b.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        FactAttemptHttpIntegrationTest.capture(SAMPLES, method, path, r);
        return r;
    }
    String location(HttpResponse<String> r) { return r.headers().firstValue("location").orElseThrow(); }
    @AfterAll static void captures() throws Exception {
        FactAttemptHttpIntegrationTest.JSON.writerWithDefaultPrettyPrinter()
                .writeValue(Path.of("target/http-fact-upgrade-samples.json").toFile(), SAMPLES);
    }
    @Test void populatedV4UpgradeAndContextRestartPreserveHistoryAndExactReplays() throws Exception {
        String createKey = UUID.randomUUID().toString(), editKey = UUID.randomUUID().toString(),
                monthlyKey = UUID.randomUUID().toString(), attemptKey = UUID.randomUUID().toString();
        String raw = FactAttemptHttpIntegrationTest.draft().toString();
        String editBody = FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion", 1).put("industry", "Food").toString();
        String path, monthlyPath;
        HttpResponse<String> created, edited, monthly, attempt;
        List<Map<String,Object>> oldVersions, oldMonthly, oldCreateKeys, oldEditKeys;
        try (var ctx = start("--spring.flyway.target=4")) {
            JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history", Integer.class)).isEqualTo(4);
            created = send("POST", "/api/applications", raw, createKey); assertThat(created.statusCode()).isEqualTo(201);
            path = location(created);
            edited = send("PUT", path, editBody, editKey); assertThat(edited.statusCode()).isEqualTo(200);
            // Populate a second immutable version using V4 SQL, without executing V5 application writes.
            new org.springframework.transaction.support.TransactionTemplate(ctx.getBean(org.springframework.transaction.PlatformTransactionManager.class))
                    .executeWithoutResult(tx -> {
                        UUID id = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
                        jdbc.update("UPDATE application_drafts SET data_version=2, industry='Legacy second version' WHERE id=?", id);
                        jdbc.update("INSERT INTO application_versions SELECT * FROM application_drafts WHERE id=?", id);
                    });
            monthly = send("POST", path + "/ai-extractions", "{\"dataVersion\":2}", monthlyKey);
            assertThat(monthly.statusCode()).isEqualTo(201); monthlyPath = location(monthly);
            assertThat(FactAttemptHttpIntegrationTest.JSON.readTree(monthly.body()).path("status").asText()).isEqualTo("SUCCEEDED");
            oldVersions = jdbc.queryForList("SELECT * FROM application_versions ORDER BY data_version");
            oldMonthly = jdbc.queryForList("SELECT * FROM ai_extractions");
            oldCreateKeys = jdbc.queryForList("SELECT * FROM application_creation_keys");
            oldEditKeys = jdbc.queryForList("SELECT * FROM application_edit_keys");
        }
        try (var ctx = start()) {
            var jdbc = ctx.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history", Integer.class)).isEqualTo(12);
            assertThat(jdbc.queryForList("SELECT * FROM application_versions ORDER BY data_version")).isEqualTo(oldVersions);
            assertThat(jdbc.queryForList("SELECT * FROM ai_extractions").stream().map(row -> { var oldColumns = new java.util.HashMap<String,Object>(); for(var column : oldMonthly.getFirst().keySet()) oldColumns.put(column,row.get(column)); return oldColumns; }).toList()).isEqualTo(oldMonthly);
            assertThat(jdbc.queryForList("SELECT * FROM application_creation_keys")).isEqualTo(oldCreateKeys);
            assertThat(jdbc.queryForList("SELECT * FROM application_edit_keys")).isEqualTo(oldEditKeys);
            same(created, send("POST", "/api/applications", raw, createKey));
            same(edited, send("PUT", path, editBody, editKey));
            same(monthly, send("POST", path + "/ai-extractions", "{\"dataVersion\":2}", monthlyKey));
            assertThat(send("GET", monthlyPath, null, null).body()).isEqualTo(monthly.body());
            assertThat(send("GET", path + "/versions/1", null, null).body()).isEqualTo(created.body());
            var current = FactAttemptHttpIntegrationTest.JSON.readTree(send("GET", path, null, null).body());
            assertThat(current.path("dataVersion").asInt()).isEqualTo(2);
            assertThat(current.path("industry").asText()).isEqualTo("Legacy second version");
            assertThat(send("GET", path + "/fact-attempts", null, null).body()).isEqualTo("[]");
            attempt = send("POST", path + "/fact-attempts", "{\"dataVersion\":2}", attemptKey);
            assertThat(attempt.statusCode()).isEqualTo(201);
            assertThat(send("POST", path + "/fact-attempts", "{\"dataVersion\":2}", UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
            var update = FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion", 2).put("industry", "Latest").toString();
            assertThat(send("PUT", path, update, UUID.randomUUID().toString()).statusCode()).isEqualTo(200);
        }
        // New Spring context, new services, repositories and datasource on the retained PostgreSQL database.
        try (var ctx = start("--loan.ai.mode=REAL")) {
            var current = send("GET", location(attempt), null, null);
            assertThat(FactAttemptHttpIntegrationTest.JSON.readTree(current.body()).path("state").asText()).isEqualTo("SUPERSEDED");
            var all = FactAttemptHttpIntegrationTest.JSON.readTree(send("GET", path + "/fact-attempts", null, null).body());
            assertThat(all.size()).isEqualTo(2);
            for (var a : all) assertThat(a.path("state").asText()).isEqualTo("SUPERSEDED");
            same(attempt, send("POST", path + "/fact-attempts", "{\"dataVersion\":2}", attemptKey));
            same(created, send("POST", "/api/applications", raw, createKey));
            same(edited, send("PUT", path, editBody, editKey));
            same(monthly, send("POST", path + "/ai-extractions", "{\"dataVersion\":2}", monthlyKey));
            assertThat(send("GET", location(attempt), null, null).body()).isEqualTo(current.body());
            assertThat(ctx.getBean(JdbcTemplate.class).queryForObject("SELECT count(*) FROM ai_extractions", Integer.class)).isEqualTo(1);
        }
    }
    void same(HttpResponse<String> a, HttpResponse<String> b) {
        assertThat(b.statusCode()).isEqualTo(a.statusCode()); assertThat(b.body()).isEqualTo(a.body());
        assertThat(b.headers().firstValue("location")).isEqualTo(a.headers().firstValue("location"));
    }
    @Test void populatedV6SummaryAndReplaySurviveV7() throws Exception {
        String schema="upgrade_016",path,attemptPath,createKey=UUID.randomUUID().toString(),advanceKey=UUID.randomUUID().toString();
        String source=com.nurlan.loanassistant.ai.DemoFactDialogueAdapter.COMPLETE;
        String[] properties={"--spring.flyway.default-schema="+schema,"--spring.datasource.hikari.schema="+schema};
        HttpResponse<String> creation,advanced;List<Map<String,Object>> history;
        try(var ctx=start(properties[0],properties[1],"--spring.flyway.target=6")) {
            path=location(send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft().put("businessDescription",source).toString(),UUID.randomUUID().toString()));
            creation=send("POST",path+"/fact-attempts","{\"dataVersion\":1}",createKey);attemptPath=location(creation);
            advanced=send("POST",attemptPath+"/advance","{\"expectedDataVersion\":1}",advanceKey);assertThat(advanced.statusCode()).isEqualTo(201);
            history=ctx.getBean(JdbcTemplate.class).queryForList("SELECT * FROM ai_extractions");
        }
        try(var ctx=start(properties)) {
            same(creation,send("POST",path+"/fact-attempts","{\"dataVersion\":1}",createKey));
            same(advanced,send("POST",attemptPath+"/advance","{\"expectedDataVersion\":1}",advanceKey));
            assertThat(ctx.getBean(JdbcTemplate.class).queryForList("SELECT * FROM ai_extractions").stream().map(row -> {
                var original=new HashMap<String,Object>();for(var col:history.getFirst().keySet())original.put(col,row.get(col));return original;
            }).toList()).isEqualTo(history);
            assertThat(ctx.getBean(JdbcTemplate.class).queryForObject("SELECT count(*) FROM ai_extractions WHERE confirmation_id IS NOT NULL OR product_version IS NOT NULL OR repayment_plan IS NOT NULL OR analysis_result IS NOT NULL",Integer.class)).isZero();
            var json=FactAttemptHttpIntegrationTest.JSON;
            var request=json.createObjectNode().put("expectedDataVersion",1).set("facts",json.readTree(advanced.body()).path("facts"));
            assertThat(send("POST",attemptPath+"/confirmations",request.toString(),UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
        }
    }
    @Test void populatedV11DialogueSurvivesV12AsLegacyUnclassifiedAndPublishesSummaryNext() throws Exception {
        String schema="upgrade_027",attemptKey=UUID.randomUUID().toString(),advanceKey=UUID.randomUUID().toString(),answerKey=UUID.randomUUID().toString();
        String[] properties={"--spring.flyway.default-schema="+schema,"--spring.datasource.hikari.schema="+schema};
        var json=FactAttemptHttpIntegrationTest.JSON;
        String path,attemptPath;HttpResponse<String> advanced,answered;
        List<Map<String,Object>> questions,answers,operations,results;
        try(var ctx=start(properties[0],properties[1],"--spring.flyway.target=11")) {
            path=location(send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft()
                .put("businessDescription",com.nurlan.loanassistant.ai.DemoFactDialogueAdapter.INCOMPLETE).toString(),UUID.randomUUID().toString()));
            attemptPath=location(send("POST",path+"/fact-attempts","{\"dataVersion\":1}",attemptKey));
            // The current code cannot publish a question on V11 (no topic column), so write the V11 row shape directly.
            var jdbc=ctx.getBean(JdbcTemplate.class);
            UUID app=UUID.fromString(path.substring(path.lastIndexOf('/')+1)),attempt=UUID.fromString(attemptPath.substring(attemptPath.lastIndexOf('/')+1)),op=UUID.randomUUID(),questionId=UUID.randomUUID();
            var fact=new com.nurlan.loanassistant.ai.BusinessFacts.Candidate(com.nurlan.loanassistant.ai.BusinessFacts.Origin.SOURCE_TEXT,1,attempt,null,"Выручка 900000 рублей в месяц.",new java.math.BigDecimal("900000"),com.nurlan.loanassistant.ai.BusinessFacts.Period.MONTH);
            var known=new com.nurlan.loanassistant.ai.BusinessFacts.MonetaryFact(com.nurlan.loanassistant.ai.BusinessFacts.State.KNOWN,new java.math.BigDecimal("900000"),com.nurlan.loanassistant.ai.BusinessFacts.Period.MONTH,List.of(fact),null);
            var unknown=new com.nurlan.loanassistant.ai.BusinessFacts.MonetaryFact(com.nurlan.loanassistant.ai.BusinessFacts.State.UNKNOWN,null,null,List.of(),null);
            var facts=new com.nurlan.loanassistant.ai.BusinessFacts(known,known,unknown,new com.nurlan.loanassistant.ai.BusinessFacts.TextFact(com.nurlan.loanassistant.ai.BusinessFacts.State.UNKNOWN,null,List.of(),null));
            var mapper=ctx.getBean(com.fasterxml.jackson.databind.ObjectMapper.class);
            String result=mapper.writeValueAsString(new com.nurlan.loanassistant.ai.FactModelResult(facts,new com.nurlan.loanassistant.ai.FactModelResult.Question("Укажите источник погашения (DEMO)."),false));
            jdbc.update("INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,purpose,attempt_id,expected_round,mode,status,accounting_status,instruction_version,schema_version,sends) VALUES(?,?,1,?,'BUSINESS_FACTS_EXTRACTION',?,0,'DEMO','RUNNING','NOT_APPLICABLE','v1','v1',0)",op,app,UUID.fromString(advanceKey),attempt);
            jdbc.update("INSERT INTO fact_advance_keys VALUES(?,?,?,?,?)",app,attempt,UUID.fromString(advanceKey),"1",op);
            jdbc.update("UPDATE ai_extractions SET status='SUCCEEDED',completed_at=clock_timestamp(),fact_result=?::jsonb WHERE operation_id=?",result,op);
            jdbc.update("UPDATE fact_attempts SET facts=?::jsonb,processed_rounds=0,state='AWAITING_ANSWER' WHERE attempt_id=?",mapper.writeValueAsString(facts),attempt);
            jdbc.update("INSERT INTO fact_questions(application_id,attempt_id,round,question_id,question,operation_id) VALUES(?,?,1,?,?,?)",app,attempt,questionId,"Укажите источник погашения (DEMO).",op);
            advanced=send("GET",attemptPath,null,null);assertThat(advanced.statusCode()).isEqualTo(200);
            var question=json.readTree(advanced.body()).path("dialogue").get(0).path("question");
            answered=send("POST",attemptPath+"/answers",json.createObjectNode().put("round",1).put("questionId",question.path("questionId").asText())
                .put("answer",com.nurlan.loanassistant.ai.DemoFactDialogueAdapter.ANSWER).toString(),answerKey);
            assertThat(answered.statusCode()).isEqualTo(201);
            questions=jdbc.queryForList("SELECT * FROM fact_questions");answers=jdbc.queryForList("SELECT * FROM fact_answers");
            operations=jdbc.queryForList("SELECT * FROM ai_extractions");results=jdbc.queryForList("SELECT * FROM fact_advance_results");
            assertThat(questions).hasSize(1);
        }
        try(var ctx=start(properties)) {
            var jdbc=ctx.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForList("SELECT topic FROM fact_questions",String.class)).containsExactly("LEGACY_UNCLASSIFIED");
            // Every pre-existing column is byte-for-byte unchanged; only the new topic column is added.
            assertThat(withoutNewColumns(jdbc.queryForList("SELECT * FROM fact_questions"),questions)).isEqualTo(questions);
            assertThat(jdbc.queryForList("SELECT * FROM fact_answers")).isEqualTo(answers);
            assertThat(withoutNewColumns(jdbc.queryForList("SELECT * FROM ai_extractions"),operations)).isEqualTo(operations);
            assertThat(jdbc.queryForList("SELECT * FROM fact_advance_results")).isEqualTo(results);
            assertThat(send("GET",attemptPath,null,null).statusCode()).isEqualTo(200);
            // The next accepted answer is processed: refreshed summary, no guessed topic and no new question.
            var next=send("POST",attemptPath+"/advance","{\"expectedDataVersion\":1}",UUID.randomUUID().toString());
            assertThat(next.statusCode()).isEqualTo(201);
            var body=json.readTree(next.body());
            assertThat(body.path("state").asText()).isEqualTo("SUMMARY_READY");assertThat(body.path("processedRounds").asInt()).isEqualTo(1);
            assertThat(body.path("dialogue")).hasSize(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_questions",Integer.class)).isEqualTo(1);
            // V12 canonical-topic uniqueness exists in PostgreSQL: unique, partial (legacy rows excluded) and on exactly application/attempt/topic.
            var index=jdbc.queryForMap("SELECT i.indisunique AS uniq,pg_get_expr(i.indpred,i.indrelid) AS pred,pg_get_indexdef(i.indexrelid) AS def FROM pg_index i JOIN pg_class c ON c.oid=i.indexrelid WHERE c.relname='fact_questions_topic_once' AND i.indrelid='fact_questions'::regclass");
            assertThat(index.get("uniq")).isEqualTo(true);
            assertThat((String)index.get("def")).contains("(application_id, attempt_id, topic)");
            assertThat((String)index.get("pred")).contains("LEGACY_UNCLASSIFIED").contains("<>");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_constraint WHERE conname='fact_questions_topic_check' AND conrelid='fact_questions'::regclass",Integer.class)).isEqualTo(1);
            // Append-only history still rejects mutation, including of the migrated topic.
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("UPDATE fact_questions SET topic='MONTHLY_REVENUE'"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        }
    }
    private static List<Map<String,Object>> withoutNewColumns(List<Map<String,Object>> rows,List<Map<String,Object>> original) {
        return rows.stream().map(row -> {var kept=new HashMap<String,Object>();for(var col:original.getFirst().keySet())kept.put(col,row.get(col));return (Map<String,Object>)kept;}).toList();
    }
    @Test void populatedV5AttemptAndCreationReplaySurviveV6() throws Exception {
        String schema="upgrade_015";
        org.flywaydb.core.Flyway.configure().dataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword())
            .schemas(schema).defaultSchema(schema).target("5").load().migrate();
        UUID attemptId=UUID.randomUUID(),k=UUID.randomUUID();String path,location,saved;
        String[] properties={"--spring.flyway.default-schema="+schema,"--spring.datasource.hikari.schema="+schema};
        try(var ctx=start(properties[0],properties[1],"--spring.flyway.target=5")) {
            var created=send("POST","/api/applications",FactAttemptHttpIntegrationTest.draft().toString(),UUID.randomUUID().toString());
            assertThat(created.statusCode()).isEqualTo(201);path=location(created);location=path+"/fact-attempts/"+attemptId;
            UUID app=UUID.fromString(path.substring(path.lastIndexOf('/')+1));
            // Populate using the V5 row shape, rather than running V6 repositories on V5.
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var instant=java.time.Instant.parse("2026-11-14T00:00:00Z");
            saved=ctx.getBean(com.fasterxml.jackson.databind.ObjectMapper.class).writeValueAsString(
                new com.nurlan.loanassistant.facts.FactAttempt(attemptId,app,1,instant,"COLLECTING",0,0,List.of(),null,List.of(),null));
            final String representation=saved,loc=location;
            new org.springframework.transaction.support.TransactionTemplate(ctx.getBean(org.springframework.transaction.PlatformTransactionManager.class)).executeWithoutResult(t -> {
                jdbc.update("INSERT INTO fact_attempts(attempt_id,application_id,data_version,created_at) VALUES(?,?,1,?)",attemptId,app,java.time.OffsetDateTime.ofInstant(instant,java.time.ZoneOffset.UTC));
                jdbc.update("INSERT INTO fact_attempt_creation_results VALUES(?,?,1,?,201,?,?)",app,k,attemptId,loc,representation);
            });
        }
        try(var ctx=start(properties)) {
            assertThat(ctx.getBean(JdbcTemplate.class).queryForObject("SELECT max(version::int) FROM flyway_schema_history",Integer.class)).isEqualTo(12);
            assertThat(send("GET",location,null,null).body()).isEqualTo(saved);
            var replay=send("POST",path+"/fact-attempts","{\"dataVersion\":1}",k.toString());
            assertThat(replay.statusCode()).isEqualTo(201);assertThat(replay.body()).isEqualTo(saved);
            assertThat(replay.headers().firstValue("location").orElseThrow()).isEqualTo(location);
        }
    }
}
