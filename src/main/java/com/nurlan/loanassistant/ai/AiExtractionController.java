package com.nurlan.loanassistant.ai;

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
@RequestMapping("/api/applications/{id}/ai-extractions")
public class AiExtractionController {
    private final AiExtractionService service;
    public AiExtractionController(AiExtractionService service) { this.service = service; }

    @PostMapping(consumes = "application/json", produces = "application/json")
    public ResponseEntity<AiExtractionOperation> start(@PathVariable String id, @RequestHeader HttpHeaders headers,
            @RequestBody JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 1 || !body.has("dataVersion")
                || !body.get("dataVersion").isIntegralNumber()) throw invalid();
        BigInteger version = body.get("dataVersion").bigIntegerValue();
        if (version.signum() <= 0 || version.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0)
            throw new ApiException(HttpStatus.BAD_REQUEST, new ApiError("VALIDATION_FAILED", "Request validation failed",
                    List.of(new ApiError.FieldError("dataVersion", "must be between 1 and 2147483647"))));
        List<String> keys = headers.get("Idempotency-Key");
        if (keys == null || keys.size() != 1) throw invalid();
        var result = service.start(uuid(id), uuid(keys.getFirst()), version.intValueExact());
        URI location = URI.create("/api/applications/" + result.operation().applicationId()
                + "/ai-extractions/" + result.operation().operationId());
        return ResponseEntity.status(result.newOperation() || !"RUNNING".equals(result.operation().status())
                ? HttpStatus.CREATED : HttpStatus.ACCEPTED).location(location).body(result.operation());
    }

    @GetMapping(value = "/{operationId}", produces = "application/json")
    public AiExtractionOperation get(@PathVariable String id, @PathVariable String operationId) {
        return service.get(uuid(id), uuid(operationId));
    }

    private UUID uuid(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) throw invalid();
        return UUID.fromString(value);
    }

    private ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request is invalid"); }
}
