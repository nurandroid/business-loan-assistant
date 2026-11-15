package com.nurlan.loanassistant.credit;
import com.fasterxml.jackson.databind.JsonNode;
import com.nurlan.loanassistant.application.*;
import java.math.BigInteger;
import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{id}/analyses")
public class AnalysisController {
    private final AnalysisService service;
    public AnalysisController(AnalysisService service){this.service=service;}
    @PostMapping(consumes="application/json",produces="application/json")
    public ResponseEntity<String> start(@PathVariable String id,@RequestHeader HttpHeaders headers,@RequestBody JsonNode body) {
        var keys=headers.get("Idempotency-Key");if(keys==null||keys.size()!=1)throw invalid();
        UUID app=uuid(id),key=uuid(keys.getFirst());
        if(body==null||!body.isObject()||body.size()!=3||!body.path("expectedDataVersion").isIntegralNumber()
                ||!body.path("confirmationId").isTextual()||!body.path("expectedProductVersion").isTextual())throw invalid();
        UUID confirmation=uuid(body.get("confirmationId").textValue());
        var version=body.get("expectedDataVersion").bigIntegerValue();String product=body.get("expectedProductVersion").textValue();
        var errors=new ArrayList<ApiError.FieldError>();
        if(version.signum()<=0||version.compareTo(BigInteger.valueOf(Integer.MAX_VALUE))>0)errors.add(new ApiError.FieldError("expectedDataVersion","must be between 1 and 2147483647"));
        if(!product.matches("[A-Za-z0-9._-]{1,64}"))errors.add(new ApiError.FieldError("expectedProductVersion","must contain 1..64 ASCII identifier characters"));
        if(!errors.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,new ApiError("VALIDATION_FAILED","Request validation failed",List.copyOf(errors)));
        var saved=service.start(app,key,new AnalysisService.Request(version.intValueExact(),confirmation,product));
        return ResponseEntity.status(saved.status()).location(URI.create(saved.location())).body(saved.body());
    }
    @GetMapping(produces="application/json") public List<AnalysisOperation> list(@PathVariable String id){return service.list(uuid(id));}
    @GetMapping(value="/{operationId}",produces="application/json") public AnalysisOperation get(@PathVariable String id,@PathVariable String operationId){return service.get(uuid(id),uuid(operationId));}
    private static UUID uuid(String value){if(value==null||!value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))throw invalid();return UUID.fromString(value);}
    private static ApiException invalid(){return AnalysisService.error(HttpStatus.BAD_REQUEST,"INVALID_REQUEST");}
}
