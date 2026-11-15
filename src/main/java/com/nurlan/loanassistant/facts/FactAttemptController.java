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
    private final FactAnswerService answers;
    private final FactAdvanceService advance;
    private final FactConfirmationService confirmations;
    public FactAttemptController(FactAttemptService service, FactAnswerService answers, FactAdvanceService advance, FactConfirmationService confirmations) { this.confirmations=confirmations; this.service = service; this.answers=answers; this.advance=advance; }

    @PostMapping(value="/{attemptId}/confirmations",consumes="application/json",produces="application/json")
    public ResponseEntity<String> confirm(@PathVariable String id,@PathVariable String attemptId,
            @RequestHeader HttpHeaders headers,@RequestBody JsonNode body) {
        var keys=headers.get("Idempotency-Key");if(keys==null||keys.size()!=1)throw invalid();
        UUID app=uuid(id),attempt=uuid(attemptId),key=uuid(keys.getFirst());
        var saved=confirmations.confirm(app,attempt,key,body);
        return ResponseEntity.status(saved.status()).location(URI.create(saved.location())).body(saved.body());
    }
    @GetMapping(value="/{attemptId}/confirmations/{confirmationId}",produces="application/json")
    public ResponseEntity<String> confirmation(@PathVariable String id,@PathVariable String attemptId,@PathVariable String confirmationId) {
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .body(confirmations.get(uuid(id),uuid(attemptId),uuid(confirmationId)));
    }
    @PostMapping(value="/{attemptId}/advance",consumes="application/json",produces="application/json")
    public ResponseEntity<String> advance(@PathVariable String id,@PathVariable String attemptId,
            @RequestHeader HttpHeaders headers,@RequestBody JsonNode body) {
        if(body==null || !body.isObject() || body.size()!=1 || !body.has("expectedDataVersion") || !body.get("expectedDataVersion").isIntegralNumber()) throw invalid();
        var keys=headers.get("Idempotency-Key");if(keys==null || keys.size()!=1) throw invalid();
        UUID app=uuid(id),attempt=uuid(attemptId),key=uuid(keys.getFirst());
        var version=body.get("expectedDataVersion").bigIntegerValue();
        if(version.signum()<=0 || version.compareTo(BigInteger.valueOf(Integer.MAX_VALUE))>0)
            throw new ApiException(HttpStatus.BAD_REQUEST,new ApiError("VALIDATION_FAILED","Request validation failed",List.of(new ApiError.FieldError("expectedDataVersion","must be between 1 and 2147483647"))));
        var saved=advance.advance(app,attempt,key,version.intValueExact());
        return ResponseEntity.status(saved.status()).location(URI.create(saved.location())).body(saved.body());
    }

    @PostMapping(value="/{attemptId}/answers",consumes="application/json",produces="application/json")
    public ResponseEntity<String> answer(@PathVariable String id,@PathVariable String attemptId,
            @RequestHeader HttpHeaders headers,@RequestBody JsonNode body) {
        if(body==null || !body.isObject() || body.size()!=3 || !body.has("round") || !body.get("round").isIntegralNumber()
                || !body.has("questionId") || !body.get("questionId").isTextual()
                || !body.has("answer") || !body.get("answer").isTextual()) throw invalid();
        var keys=headers.get("Idempotency-Key");
        if(keys==null || keys.size()!=1) throw invalid();
        UUID app=uuid(id), attempt=uuid(attemptId), key=uuid(keys.getFirst()), question=uuid(body.get("questionId").textValue());
        var round=body.get("round").bigIntegerValue();
        if(round.signum()<=0 || round.compareTo(BigInteger.valueOf(5))>0)
            throw new ApiException(HttpStatus.BAD_REQUEST,new ApiError("VALIDATION_FAILED","Request validation failed",
                List.of(new ApiError.FieldError("round","must be between 1 and 5"))));
        String original=body.get("answer").textValue();
        FactAnswerValidator.normalize(original);
        var saved=answers.answer(app,attempt,key,round.intValueExact(),question,original);
        return ResponseEntity.status(saved.status()).location(URI.create(saved.location())).body(saved.body());
    }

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
