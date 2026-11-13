package com.nurlan.loanassistant.application;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications")
public class ApplicationController {
    private final ApplicationService service;
    private final ApplicationRequestValidator validator;

    public ApplicationController(ApplicationService service, ApplicationRequestValidator validator) {
        this.service = service;
        this.validator = validator;
    }

    @PostMapping(consumes = "application/json", produces = "application/json")
    public ResponseEntity<ApplicationDraft> create(@RequestHeader HttpHeaders headers,
            @RequestBody CreateApplicationRequest request) {
        List<String> keys = headers.get("Idempotency-Key");
        if (keys == null || keys.size() != 1) throw invalidUuid();
        UUID key = uuid(keys.getFirst());
        CreateApplicationRequest normalized = validator.normalize(request);
        ApplicationDraft result = service.create(key, normalized);
        return ResponseEntity.created(URI.create("/api/applications/" + result.id())).body(result);
    }

    @GetMapping(value = "/{id}", produces = "application/json")
    public ApplicationDraft get(@PathVariable String id) { return service.get(uuid(id)); }

    @PutMapping(value = "/{id}", consumes = "application/json", produces = "application/json")
    public ApplicationDraft update(@PathVariable String id, @RequestHeader HttpHeaders headers,
            @RequestBody UpdateApplicationRequest request) {
        List<String> keys = headers.get("Idempotency-Key");
        if (keys == null || keys.size() != 1) throw invalidUuid();
        return service.update(uuid(id), uuid(keys.getFirst()), validator.normalize(request));
    }

    @GetMapping(value = "/{id}/versions/{dataVersion}", produces = "application/json")
    public ApplicationDraft version(@PathVariable String id, @PathVariable String dataVersion) {
        if (!dataVersion.matches("[0-9]+")) throw invalidUuid();
        int version;
        try { version = Integer.parseInt(dataVersion); }
        catch (NumberFormatException ex) { throw invalidUuid(); }
        if (version < 1) throw invalidUuid();
        return service.version(uuid(id), version);
    }

    private UUID uuid(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))
            throw invalidUuid();
        return UUID.fromString(value);
    }

    private ApiException invalidUuid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "A single canonical UUID is required");
    }
}
