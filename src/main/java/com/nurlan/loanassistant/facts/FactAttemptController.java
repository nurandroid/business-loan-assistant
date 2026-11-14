package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.JsonNode;
import com.nurlan.loanassistant.application.ApiError;
import com.nurlan.loanassistant.application.ApiException;
import java.math.BigInteger;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{id}/fact-attempts")
public class FactAttemptController {
    private final FactAttemptService service;
    public FactAttemptController(FactAttemptService service) { this.service = service; }

    @PostMapping(consumes = "application/json", produces = "application/json")
    public ResponseEntity<String> create(@PathVariable String id, @RequestHeader HttpHeaders headers,
            @RequestBody JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 1 || !body.has("dataVersion")
                || !body.get("dataVersion").isIntegralNumber()) throw invalid();
        List<String> keys = headers.get("Idempotency-Key");
        if (keys == null || keys.size() != 1) throw invalid();
        UUID applicationId = uuid(id), key = uuid(keys.getFirst());
        BigInteger version = body.get("dataVersion").bigIntegerValue();
        if (version.signum() <= 0 || version.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0)
            throw new ApiException(HttpStatus.BAD_REQUEST, new ApiError("VALIDATION_FAILED", "Request validation failed",
                    List.of(new ApiError.FieldError("dataVersion", "must be between 1 and 2147483647"))));
        // Transactional proxy commits (including deferred constraints) before returning the saved response.
        var result = service.create(applicationId, key, version.intValueExact());
        return ResponseEntity.status(result.status()).location(URI.create(result.location())).body(result.body());
    }

    @GetMapping(produces = "application/json")
    public List<FactAttempt> list(@PathVariable String id) { return service.list(uuid(id)); }

    @GetMapping(value = "/{attemptId}", produces = "application/json")
    public FactAttempt get(@PathVariable String id, @PathVariable String attemptId) {
        return service.get(uuid(id), uuid(attemptId));
    }

    private UUID uuid(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) throw invalid();
        return UUID.fromString(value);
    }
    private ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request is invalid"); }
}
