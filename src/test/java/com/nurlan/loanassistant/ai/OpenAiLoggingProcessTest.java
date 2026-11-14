package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.openai.core.LogLevel;
import com.sun.net.httpserver.HttpServer;
import okhttp3.EventListener;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiLoggingProcessTest {
    private static final String SOURCE_MARKER = "task007-private-source-2c8e3f91";
    private static final String ERROR_MARKER = "task007-provider-error-7b4d9a02";
    private static final String SOURCE = "Monthly revenue 900000 RUB. " + SOURCE_MARKER;
    @TempDir Path temporary;

    @ParameterizedTest
    @ValueSource(strings = {"monthly", "facts", "dialogue"})
    void debugEnvironmentCannotLeakRequestsResponsesOrKeyInFreshJvm(String operation) throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<String> receivedSource = new AtomicReference<>();
        AtomicReference<String> receivedAuthorization = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/responses", exchange -> {
            try {
                requests.incrementAndGet();
                receivedSource.set(new ObjectMapper().readTree(exchange.getRequestBody()).path("input").asText());
                receivedAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                byte[] body = ("{\"error\":{\"message\":\"" + ERROR_MARKER
                        + "\",\"type\":\"authentication_error\"}}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(401, body.length);
                exchange.getResponseBody().write(body);
            } finally { exchange.close(); }
        });
        Process child = null;
        server.start();
        try {
            Path stdoutFile = temporary.resolve("stdout.txt");
            Path stderrFile = temporary.resolve("stderr.txt");
            String java = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
            String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
            ProcessBuilder command = new ProcessBuilder(java, "-cp", classpath, Probe.class.getName(),
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1", operation);
            // Do not inherit credentials, JVM injection options, proxies or SDK settings.
            // Retain only basic OS paths needed by the Windows JVM.
            var environment = command.environment();
            environment.clear();
            for (String name : List.of("SystemRoot", "WINDIR", "TEMP", "TMP")) {
                String value = System.getenv(name);
                if (value != null) environment.put(name, value);
            }
            environment.put("OPENAI_LOG", "debug");
            environment.put("OPENAI_API_KEY", OpenAiMonthlyRevenueExtractor.TEST_KEY);
            command.redirectOutput(stdoutFile.toFile()).redirectError(stderrFile.toFile());
            child = command.start();
            assertThat(child.waitFor(15, TimeUnit.SECONDS)).as("child must terminate within test deadline").isTrue();
            String stdout = Files.readString(stdoutFile);
            String stderr = Files.readString(stderrFile);
            for (String secret : List.of(SOURCE_MARKER, ERROR_MARKER, OpenAiMonthlyRevenueExtractor.TEST_KEY)) {
                assertThat(stdout.contains(secret)).as("sensitive fixture absent from stdout").isFalse();
                assertThat(stderr.contains(secret)).as("sensitive fixture absent from stderr").isFalse();
            }
            assertThat(child.exitValue()).isZero();
            assertThat(stdout.strip()).isEqualTo("ERROR=AUTHENTICATION_PERMISSION;SENDS=1;CAUSE=false");
            assertThat(stderr).isBlank();
            assertThat(requests).hasValue(1);
            if ("dialogue".equals(operation))
                assertThat(new ObjectMapper().readTree(receivedSource.get()).path("businessDescription").asText()).isEqualTo(SOURCE);
            else assertThat(receivedSource.get()).isEqualTo(SOURCE);
            assertThat(receivedAuthorization.get()).isEqualTo("Bearer " + OpenAiMonthlyRevenueExtractor.TEST_KEY);
        } finally {
            if (child != null && child.isAlive()) {
                child.destroyForcibly();
                child.waitFor(5, TimeUnit.SECONDS);
            }
            server.stop(0);
        }
    }

    /** Separate JVM entry point: never constructs a production adapter or reads a real key. */
    public static final class Probe {
        public static void main(String[] args) {
            if (LogLevel.Companion.fromEnv() != LogLevel.DEBUG
                    || !OpenAiMonthlyRevenueExtractor.TEST_KEY.equals(System.getenv("OPENAI_API_KEY"))) {
                throw new AssertionError("Isolated logging test environment is incorrect");
            }
            var adapter = OpenAiMonthlyRevenueExtractor.forLocalTests(args[0],
                    Duration.ofSeconds(2), Duration.ofSeconds(5), EventListener.NONE);
            try {
                if ("dialogue".equals(args[1])) {
                    OpenAiFactDialogueAdapter.forLocalTests(args[0], Duration.ofSeconds(2), Duration.ofSeconds(5), EventListener.NONE)
                            .process(new FactDialogueInput(java.util.UUID.fromString("11111111-1111-4111-8111-111111111111"),1,SOURCE,0,java.util.List.of()));
                } else if ("facts".equals(args[1])) {
                    OpenAiBusinessFactsExtractor.forLocalTests(args[0], Duration.ofSeconds(2), Duration.ofSeconds(5), EventListener.NONE)
                            .extract(new BusinessFactsInput(java.util.UUID.fromString("11111111-1111-4111-8111-111111111111"), 1, SOURCE));
                } else adapter.extract(SOURCE);
                throw new AssertionError("Expected authentication failure");
            } catch (ExtractionException error) {
                System.out.println("ERROR=" + error.kind() + ";SENDS=" + error.metadata().sends()
                        + ";CAUSE=" + (error.getCause() != null));
            }
        }
    }
}
