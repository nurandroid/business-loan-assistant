package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.JsonNode;
import com.nurlan.loanassistant.application.ApiException;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{id}/fact-attempts/{attemptId}/confirmations")
public class FactCorrectionController {
    private final FactCorrectionService corrections;
    private final ConfirmationContextService contexts;
    public FactCorrectionController(FactCorrectionService corrections,ConfirmationContextService contexts){this.corrections=corrections;this.contexts=contexts;}
    @PostMapping(value="/{baseConfirmationId}/corrections",consumes="application/json",produces="application/json")
    public ResponseEntity<String> correct(@PathVariable String id,@PathVariable String attemptId,@PathVariable String baseConfirmationId,
            @RequestHeader HttpHeaders headers,@RequestBody JsonNode body) {
        var keys=headers.get("Idempotency-Key");if(keys==null||keys.size()!=1)throw invalid();
        var saved=corrections.correct(uuid(id),uuid(attemptId),uuid(baseConfirmationId),uuid(keys.getFirst()),body);
        return ResponseEntity.status(saved.status()).location(URI.create(saved.location())).body(saved.body());
    }
    @PostMapping(value="/{baseConfirmationId}/corrections/preview",consumes="application/json",produces="application/json")
    public FactCorrectionService.Preview preview(@PathVariable String id,@PathVariable String attemptId,@PathVariable String baseConfirmationId,@RequestBody JsonNode body) {
        return corrections.preview(uuid(id),uuid(attemptId),uuid(baseConfirmationId),body);
    }
    @GetMapping(produces="application/json")
    public ConfirmationContextService.Context context(@PathVariable String id,@PathVariable String attemptId){return contexts.get(uuid(id),uuid(attemptId));}
    private static UUID uuid(String value){if(!value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))throw invalid();return UUID.fromString(value);}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","Request is invalid");}
}
