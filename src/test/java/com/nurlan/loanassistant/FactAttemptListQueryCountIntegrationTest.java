package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nurlan.loanassistant.facts.FactAttempt;
import com.nurlan.loanassistant.facts.FactAttemptRepository;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-042: {@code FactAttemptRepository.list} reads the attempts of an application with a constant number of SELECT statements.
 * The statements are counted at the JDBC driver boundary (every executed prepared statement), only for the repository call;
 * fixture setup through HTTP is not counted. The batched result must equal the per-attempt reads of {@code find}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "loan.ai.mode=DEMO")
@Testcontainers
class FactAttemptListQueryCountIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", DB::getJdbcUrl);
        p.add("spring.datasource.username", DB::getUsername);
        p.add("spring.datasource.password", DB::getPassword);
    }

    @LocalServerPort int port;
    @Autowired DataSource dataSource;
    @Autowired ObjectMapper mapper;
    final HttpClient client = HttpClient.newHttpClient();

    static final String BAKERY = """
            {"businessName":"Учебная пекарня","industry":"Производство продуктов","businessAgeMonths":18,"requestedAmount":600000,
            "termMonths":12,"loanPurpose":"Пополнение запасов","businessDescription":"Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц."}""";

    HttpResponse<String> call(String method, String path, String body) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json");
        if (!method.equals("GET")) b.header("Idempotency-Key", UUID.randomUUID().toString());
        var r = client.send(b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).as(method + " " + path + " " + r.body()).isIn(200, 201);
        return r;
    }

    /** Creates an attempt, answers its question and confirms it when {@code confirm}; returns the attempt path. */
    String attempt(String app, boolean confirm) throws Exception {
        String path = call("POST", app + "/fact-attempts", "{\"dataVersion\":1}").headers().firstValue("location").orElseThrow();
        JsonNode first = mapper.readTree(call("POST", path + "/advance", "{\"expectedDataVersion\":1}").body());
        if (!confirm) return path;
        JsonNode q = first.at("/dialogue").get(first.at("/dialogue").size() - 1).path("question");
        call("POST", path + "/answers", mapper.createObjectNode().put("round", q.path("round").asInt())
                .put("questionId", q.path("questionId").asText()).put("answer", "Источник: бизнес.").toString());
        JsonNode summary = mapper.readTree(call("POST", path + "/advance", "{\"expectedDataVersion\":1}").body());
        assertThat(summary.path("state").asText()).isEqualTo("SUMMARY_READY");
        call("POST", path + "/confirmations", "{\"expectedDataVersion\":1,\"facts\":" + summary.path("facts") + "}");
        return path;
    }

    /** A JdbcTemplate over the same database whose statements are recorded when executed. */
    JdbcTemplate counting(List<String> executed) {
        return new JdbcTemplate(new AbstractDataSource() {
            @Override public Connection getConnection() throws java.sql.SQLException { return wrap(dataSource.getConnection()); }
            @Override public Connection getConnection(String u, String p) throws java.sql.SQLException { return wrap(dataSource.getConnection(u, p)); }
            Connection wrap(Connection real) {
                return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Connection.class}, (proxy, m, args) -> {
                    Object result = invoke(real, m, args);
                    if (m.getName().equals("prepareStatement") && result instanceof PreparedStatement ps) {
                        String sql = (String) args[0];
                        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {PreparedStatement.class}, (p2, m2, a2) -> {
                            if (m2.getName().startsWith("execute")) executed.add(sql);
                            return invoke(ps, m2, a2);
                        });
                    }
                    if (m.getName().equals("createStatement")) throw new AssertionError("unexpected unprepared statement");
                    return result;
                });
            }
            Object invoke(Object target, java.lang.reflect.Method m, Object[] args) throws Throwable {
                try { return m.invoke(target, args); }
                catch (InvocationTargetException ex) { throw ex.getCause(); }
            }
        });
    }

    List<String> selects(List<String> executed) {
        return executed.stream().filter(s -> s.stripLeading().regionMatches(true, 0, "SELECT", 0, 6)
                || s.stripLeading().regionMatches(true, 0, "WITH", 0, 4)).toList();
    }

    @Test void listUsesAConstantNumberOfSelectsAndEqualsPerAttemptReads() throws Exception {
        String appPath = call("POST", "/api/applications", BAKERY).headers().firstValue("location").orElseThrow();
        UUID app = UUID.fromString(appPath.substring(appPath.lastIndexOf('/') + 1));

        attempt(appPath, true);                                  // one attempt, confirmed
        List<String> executedOne = new CopyOnWriteArrayList<>();
        var repositoryOne = new FactAttemptRepository(counting(executedOne), mapper);
        List<FactAttempt> one = repositoryOne.list(app);
        assertThat(one).hasSize(1);
        assertThat(one.get(0).confirmationId()).isNotNull();

        attempt(appPath, false);                                 // open attempts and further confirmed ones
        attempt(appPath, true);
        attempt(appPath, false);
        attempt(appPath, true);
        List<String> executedMany = new CopyOnWriteArrayList<>();
        var repositoryMany = new FactAttemptRepository(counting(executedMany), mapper);
        List<FactAttempt> many = repositoryMany.list(app);
        assertThat(many).hasSize(5);
        assertThat(many.stream().filter(a -> a.confirmationId() != null)).hasSize(3);

        // The count is constant, at most four, and statements are only SELECTs (no hidden writes).
        assertThat(selects(executedOne)).as("one confirmed attempt: %s", executedOne).hasSize(4);
        assertThat(selects(executedMany)).as("five attempts, three confirmed: %s", executedMany).hasSize(4);
        assertThat(executedOne).hasSameSizeAs(selects(executedOne));
        assertThat(executedMany).hasSameSizeAs(selects(executedMany));

        // Same representation and ordering as the unbatched per-attempt read.
        var plain = new FactAttemptRepository(new JdbcTemplate(dataSource), mapper);
        List<FactAttempt> viaFind = new ArrayList<>();
        for (FactAttempt a : many) viaFind.add(plain.find(app, a.attemptId()).orElseThrow());
        assertThat(many).isEqualTo(viaFind);
        assertThat(many).extracting(FactAttempt::createdAt).isSorted();
        assertThat(many.stream().map(a -> a.dialogue().size()).distinct().count()).isGreaterThanOrEqualTo(1);
        assertThat(new FactAttemptRepository(new JdbcTemplate(dataSource), mapper).list(UUID.randomUUID())).isEmpty();

        // And the HTTP list still returns the same attempts in the same order.
        JsonNode http = mapper.readTree(call("GET", appPath + "/fact-attempts", null).body());
        var items = http.isArray() ? http : http.path("attempts");
        assertThat(items.size()).isEqualTo(5);
        for (int i = 0; i < 5; i++) assertThat(items.get(i).path("attemptId").asText()).isEqualTo(many.get(i).attemptId().toString());
    }
}
