package com.nurlan.loanassistant.manager;

import com.fasterxml.jackson.databind.JsonNode;
import com.nurlan.loanassistant.application.*;
import java.math.BigInteger;
import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import static com.nurlan.loanassistant.manager.ManagerReview.*;

@RestController
@RequestMapping("/api/manager")
public class ManagerReviewController {
    private static final Set<String> STATUSES = Set.of("NEW", "IN_PROGRESS", "CLOSED");
    private final ManagerReviewService service;
    public ManagerReviewController(ManagerReviewService service) { this.service = service; }

    @GetMapping(value = "/reviews", produces = "application/json")
    public List<Summary> list(@RequestParam MultiValueMap<String, String> query) {
        if (!Set.of("scope", "status", "confirmationScope").containsAll(query.keySet()) || query.values().stream().anyMatch(v -> v.size() != 1)) throw invalid();
        String scope = query.getFirst("scope"), status = query.getFirst("status");
        if (scope == null) scope = "current";
        if (!Set.of("current", "all").contains(scope)) throw validation("scope", "must be current or all");
        if (status != null && !STATUSES.contains(status)) throw validation("status", "must be NEW, IN_PROGRESS or CLOSED");
        String confirmationScope=query.getFirst("confirmationScope");if(confirmationScope==null)confirmationScope="all";
        if(!Set.of("active","all").contains(confirmationScope))throw validation("confirmationScope","must be active or all");
        return service.list(scope, status, confirmationScope);
    }

    @GetMapping(value = "/applications/{id}/reviews/{operationId}", produces = "application/json")
    public Materials get(@PathVariable String id, @PathVariable String operationId) {
        return service.get(uuid(id), uuid(operationId));
    }

    @GetMapping(value = "/applications/{id}/reviews/{operationId}/actions/{actionId}", produces = "application/json")
    public ResponseEntity<String> action(@PathVariable String id, @PathVariable String operationId, @PathVariable String actionId) {
        return ResponseEntity.ok().body(service.action(uuid(id), uuid(operationId), uuid(actionId)).body());
    }

    @PostMapping(value = "/applications/{id}/reviews/{operationId}/take", consumes = "application/json", produces = "application/json")
    public ResponseEntity<String> take(@PathVariable String id, @PathVariable String operationId,
            @RequestHeader HttpHeaders headers, @RequestBody JsonNode body) {
        return act(id, operationId, headers, body, "TAKE");
    }

    @PostMapping(value = "/applications/{id}/reviews/{operationId}/close", consumes = "application/json", produces = "application/json")
    public ResponseEntity<String> close(@PathVariable String id, @PathVariable String operationId,
            @RequestHeader HttpHeaders headers, @RequestBody JsonNode body) {
        return act(id, operationId, headers, body, "CLOSE");
    }

    private ResponseEntity<String> act(String id, String operationId, HttpHeaders headers, JsonNode body, String action) {
        UUID app = uuid(id), op = uuid(operationId);
        var keys = headers.get("Idempotency-Key");
        if (keys == null || keys.size() != 1) throw invalid();
        UUID key = uuid(keys.getFirst());
        if (body == null || !body.isObject() || !body.path("expectedDataVersion").isIntegralNumber()
                || !body.path("expectedReviewStatus").isTextual()) throw invalid();
        var names = new HashSet<String>(); body.fieldNames().forEachRemaining(names::add);
        if (!Set.of("expectedDataVersion", "expectedReviewStatus", "comment").containsAll(names)) throw invalid();
        var c = body.get("comment");
        if (c != null && !c.isNull() && !c.isTextual()) throw invalid();
        var version = body.get("expectedDataVersion").bigIntegerValue();
        if (version.signum() <= 0 || version.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0)
            throw validation("expectedDataVersion", "must be between 1 and 2147483647");
        String expected = body.get("expectedReviewStatus").textValue();
        if (!STATUSES.contains(expected)) throw validation("expectedReviewStatus", "must be NEW, IN_PROGRESS or CLOSED");
        String comment = c == null || c.isNull() ? null : c.textValue();
        if (comment != null) {
            if (comment.length() > 2000 || !validUnicode(comment))
                throw validation("comment", "must contain at most 2000 UTF-16 code units, no NUL or unpaired surrogates");
            comment = comment.strip();
            if (comment.isEmpty()) comment = null;
        }
        if ("CLOSE".equals(action) && comment == null) throw validation("comment", "is required and must not be blank");
        var saved = service.act(app, op, key, action, new Command(version.intValueExact(), expected, comment));
        return ResponseEntity.status(saved.status()).location(URI.create(saved.location())).body(saved.body());
    }

    private static boolean validUnicode(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == 0 || Character.isLowSurrogate(c)) return false;
            if (Character.isHighSurrogate(c) && (++i >= text.length() || !Character.isLowSurrogate(text.charAt(i)))) return false;
        }
        return true;
    }
    private static UUID uuid(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) throw invalid();
        return UUID.fromString(value);
    }
    private static ApiException invalid() { return ManagerReviewService.error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST"); }
    private static ApiException validation(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, new ApiError("VALIDATION_FAILED", "Request validation failed", List.of(new ApiError.FieldError(field, message))));
    }
}
