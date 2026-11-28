package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.JsonValue;
import com.openai.core.LogLevel;
import com.openai.core.RequestOptions;
import com.openai.core.Timeout;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;
import com.openai.models.Reasoning;
import com.openai.models.ReasoningEffort;
import com.openai.models.responses.*;
import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.OkHttpClient;

import java.io.IOException;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import static com.nurlan.loanassistant.ai.ExtractionException.Kind.*;

/** Explicitly constructed only: no Spring component, startup hook, or configurable production URL. */
final class OpenAiExtractionCall {
    static final String MODEL = OpenAiMonthlyRevenueExtractor.MODEL;
    static final String TEST_KEY = "fictional-task007-secret-marker";
    private final String instructionResource;
    private final String instructionVersion;
    private final String schemaVersion;
    private final String schemaResource;
    private final String formatName;
    private final int maxOutputTokens;
    private final String apiKey;
    private final String baseUrl;
    private final Duration attemptTimeout;
    private final Duration operationTimeout;
    private final EventListener events;

    OpenAiExtractionCall(String apiKey, String baseUrl, Duration attemptTimeout,
                         Duration operationTimeout, EventListener events, String instructionResource,
                         String schemaResource, String formatName, int maxOutputTokens) {
        this(apiKey, baseUrl, attemptTimeout, operationTimeout, events, instructionResource, "v1",
                schemaResource, formatName, maxOutputTokens);
    }

    OpenAiExtractionCall(String apiKey, String baseUrl, Duration attemptTimeout,
                         Duration operationTimeout, EventListener events, String instructionResource,
                         String instructionVersion, String schemaResource, String formatName, int maxOutputTokens) {
        this(apiKey, baseUrl, attemptTimeout, operationTimeout, events, instructionResource, instructionVersion,
                "v1", schemaResource, formatName, maxOutputTokens);
    }

    /** Explicit schema version: used where a newer provider schema resource is selected. */
    OpenAiExtractionCall(String apiKey, String baseUrl, Duration attemptTimeout,
                         Duration operationTimeout, EventListener events, String instructionResource,
                         String instructionVersion, String schemaVersion, String schemaResource,
                         String formatName, int maxOutputTokens) {
        this.schemaVersion = schemaVersion;
        this.instructionVersion = instructionVersion;
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.attemptTimeout = attemptTimeout;
        this.operationTimeout = operationTimeout;
        this.events = events;
        this.instructionResource = instructionResource;
        this.schemaResource = schemaResource;
        this.formatName = formatName;
        this.maxOutputTokens = maxOutputTokens;
    }

    /** Loopback-only test seam: always uses a fixed fictional key, never accepts a real credential. */
    static void validateTestEndpoint(String baseUrl, Duration attempt, Duration operation) {
        URI uri = URI.create(baseUrl);
        if (!"http".equals(uri.getScheme()) || !"127.0.0.1".equals(uri.getHost()) || uri.getPort() < 1
                || !"/v1".equals(uri.getPath()) || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null
                || attempt.isNegative() || attempt.isZero() || operation.isNegative() || operation.isZero()) {
            throw new IllegalArgumentException("Only a loopback HTTP test URL and positive timeouts are allowed");
        }
    }

    interface Decoder<T> { T decode(String text, ExtractionMetadata metadata); }

    <T> T execute(String source, Decoder<T> decoder) {
        long started = System.nanoTime();
        int sends = 0;
        if (apiKey == null || apiKey.isBlank() || apiKey.chars().anyMatch(ch -> ch <= 32 || ch == 127)) throw failure(CONFIGURATION, started, sends);
        final ResponseCreateParams params;
        try {
            var schema = ResponseFormatTextJsonSchemaConfig.Schema.builder();
            Map<String, Object> fields = new ObjectMapper().readValue(resource(schemaResource),
                    new TypeReference<Map<String, Object>>() {});
            fields.forEach((name, value) -> schema.putAdditionalProperty(name, JsonValue.from(value)));
            params = ResponseCreateParams.builder().model(MODEL)
                    .instructions(resource(instructionResource)).input(source)
                    .reasoning(Reasoning.builder().effort(ReasoningEffort.NONE).build())
                    .text(ResponseTextConfig.builder().format(ResponseFormatTextJsonSchemaConfig.builder()
                            .name(formatName).schema(schema.build()).strict(true).build()).build())
                    .maxOutputTokens(maxOutputTokens).store(false).background(false).build();
        } catch (Exception ignored) {
            throw failure(CONFIGURATION, started, sends);
        }
        // SDK retries are disabled. The only retry loop is below (two SDK calls maximum).
        // Disable native reconnects/redirects; also reject any HTTP follow-up before it can send.
        Set<Call> networkCalls = Collections.newSetFromMap(new IdentityHashMap<>());
        OkHttpClient transport = new OkHttpClient.Builder().retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false).proxy(Proxy.NO_PROXY)
                .eventListener(events).addNetworkInterceptor(chain -> {
                    synchronized (networkCalls) {
                        if (!networkCalls.add(chain.call())) throw new IOException("HTTP follow-up disabled");
                    }
                    if (boundedFormat()) {
                        okio.Buffer buffer = new okio.Buffer();
                        chain.request().body().writeTo(buffer);
                        if (buffer.size() > 1048576) throw ExtractionException.capacity(metadata(started, networkCalls.size(), null, null));
                    }
                    var response = chain.proceed(chain.request());
                    if (boundedFormat() && response.peekBody(2097153).contentLength() > 2097152) {
                        response.close();
                        throw ExtractionException.capacity(metadata(started, networkCalls.size(), null, null));
                    }
                    // OkHttp can internally repeat a 503 with Retry-After: 0 even when reconnect
                    // retries are disabled. Defer that decision to our single accounted retry.
                    if (response.code() == 503 && "0".equals(response.header("Retry-After")))
                        return response.newBuilder().header("Retry-After", "1").build();
                    return response;
                }).build();
        OpenAIClient client = null;
        try {
            client = OpenAIOkHttpClient.builder().apiKey(apiKey).baseUrl(baseUrl)
                // Override the SDK environment default for both production and loopback tests.
                .logLevel(LogLevel.OFF).okHttpClient(transport).maxRetries(0).build();
            while (sends < 2) {
                Duration remaining = operationTimeout.minusNanos(System.nanoTime() - started);
                if (remaining.isNegative() || remaining.isZero()) throw failure(TIMEOUT_CONNECTION, started, sends);
                Duration budget = remaining.compareTo(attemptTimeout) < 0 ? remaining : attemptTimeout;
                if (budget.toMillis() < 1) throw failure(TIMEOUT_CONNECTION, started, sends);
                Timeout timeout = Timeout.builder().request(budget)
                        .connect(min(budget, Duration.ofSeconds(3)))
                        .read(budget).write(min(budget, Duration.ofSeconds(5))).build();
                // Durable record BEFORE the possible send. If it cannot be written (or the operation is
                // already terminal/expired) nothing is sent: a proven zero-send for this attempt.
                var recorder = ProviderSends.current();
                if (recorder != null && !recorder.begin(sends + 1)) throw failure(CONFIGURATION, started, sends);
                sends++;
                try {
                    Response response = client.responses().create(params,
                            RequestOptions.builder().timeout(timeout).build());
                    if (recorder != null) {
                        var seen = response.usage();
                        recorder.responded(sends, seen.map(ResponseUsage::inputTokens).orElse(null),
                                seen.map(ResponseUsage::outputTokens).orElse(null));
                    }
                    return decode(response, decoder, started, sends);
                } catch (ExtractionException safe) {
                    throw safe;
                } catch (OpenAIServiceException error) {
                    int status = error.statusCode();
                    // An HTTP error response arrived but carries no usable usage: the send stays UNKNOWN.
                    if (recorder != null) recorder.responded(sends, null, null);
                    var kind = status == 401 || status == 403 ? AUTHENTICATION_PERMISSION
                            : status == 429 ? RATE_LIMIT : PROVIDER;
                    boolean retryable = status == 408 || status == 409 || status == 429 || status >= 500;
                    if (!retryable || sends == 2) throw failure(kind, started, sends);
                } catch (RuntimeException error) {
                    if (!isNetworkFailure(error)) throw failure(INVALID_RESPONSE, started, sends);
                    if (sends == 2) throw failure(TIMEOUT_CONNECTION, started, sends);
                }
            }
            throw failure(PROVIDER, started, sends);
        } catch (ExtractionException safe) {
            throw safe;
        } catch (RuntimeException ignored) {
            throw failure(CONFIGURATION, started, sends);
        } finally {
            // Owned per-operation transport: cancel actual calls, evict connections, stop dispatcher.
            // No future/executor wrapper leaves a synchronous SDK call running after return.
            transport.dispatcher().cancelAll();
            if (client != null) client.close();
            transport.connectionPool().evictAll();
            transport.dispatcher().executorService().shutdownNow();
        }
    }

    private <T> T decode(Response response, Decoder<T> decoder, long started, int sends) {
        var usage = response.usage();
        ExtractionMetadata metadata = metadata(started, sends,
                usage.map(ResponseUsage::inputTokens).orElse(null), usage.map(ResponseUsage::outputTokens).orElse(null));
        if (response.status().filter(ResponseStatus.INCOMPLETE::equals).isPresent())
            throw safeFailure(INCOMPLETE, metadata);
        if (response.error().isPresent() || response.status().filter(ResponseStatus.FAILED::equals).isPresent())
            throw safeFailure(PROVIDER, metadata);
        if (response.status().filter(ResponseStatus.COMPLETED::equals).isEmpty())
            throw safeFailure(INCOMPLETE, metadata);
        if (response.output().size() != 1 || !response.output().getFirst().isMessage())
            throw safeFailure(INVALID_RESPONSE, metadata);
        var message = response.output().getFirst().asMessage();
        if (message.content().stream().anyMatch(ResponseOutputMessage.Content::isRefusal))
            throw safeFailure(REFUSAL, metadata);
        if (!message.status().equals(ResponseOutputMessage.Status.COMPLETED)
                || message.content().size() != 1 || !message.content().getFirst().isOutputText())
            throw safeFailure(INVALID_RESPONSE, metadata);
        return decoder.decode(message.content().getFirst().asOutputText().text(), metadata);
    }

    private static boolean isNetworkFailure(Throwable error) {
        // SDK 4.101.0 wraps body-read timeouts in OpenAIInvalidDataException, unlike
        // connect failures. Inspect types only; never expose original messages or causes.
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof OpenAIIoException || cause instanceof java.io.InterruptedIOException
                    || cause instanceof java.net.SocketException || cause instanceof java.io.EOFException) return true;
        }
        return false;
    }

    private static Duration min(Duration a, Duration b) { return a.compareTo(b) < 0 ? a : b; }
    /** Formats whose serialized request (1 MiB) and raw HTTP response (2 MiB) are bounded before SDK decoding. */
    private boolean boundedFormat() {return Set.of("fact_dialogue_v1","fact_dialogue_v2","credit_analysis_v1").contains(formatName);}

    private static String resource(String name) throws IOException {
        try (var stream = OpenAiExtractionCall.class.getResourceAsStream("/ai/" + name)) {
            if (stream == null) throw new IOException("Missing extraction resource");
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private ExtractionException failure(ExtractionException.Kind kind, long started, int sends) {
        return safeFailure(kind, metadata(started, sends, null, null));
    }

    private ExtractionException safeFailure(ExtractionException.Kind kind, ExtractionMetadata metadata) {
        return new ExtractionException(kind, metadata, !"monthly_revenue_v1".equals(formatName));
    }

    private ExtractionMetadata metadata(long started, int sends, Long input, Long output) {
        return new ExtractionMetadata(MODEL, instructionVersion, schemaVersion,
                Duration.ofNanos(System.nanoTime() - started), sends, input, output);
    }
}
