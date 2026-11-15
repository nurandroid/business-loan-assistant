package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;

/** Exact prepared cases, never a general decision algorithm. UUIDs/evidence do not select a verdict. */
public final class DemoAnalysisAdapter implements AnalysisAdapter {
    public static final class Unsupported extends RuntimeException {}
    private final ObjectMapper json=new ObjectMapper();
    public AnalysisResult analyze(AnalysisInput input) {
        var fixture=match(input);
        if(fixture==null)throw new Unsupported();
        var metadata=new ExtractionMetadata(null,null,null,Duration.ZERO,0,null,null);
        return AnalysisResponseValidator.validate(fixture.get("wire").toString(),input,metadata);
    }
    @Override public boolean supports(AnalysisInput input) {return match(input)!=null;}
    private JsonNode match(AnalysisInput input) {
        try(var stream=getClass().getResourceAsStream("/ai/credit-analysis-demo-v1.json")) {
            var cases=json.readTree(stream);
            for(var fixture:cases) {
                if(!same(fixture.get("application"),json.valueToTree(input.application())))continue;
                if(!same(fixture.get("loanTerms"),json.valueToTree(input.loanTerms())))continue;
                ObjectNode canonical=json.createObjectNode();
                for(String name:java.util.List.of("monthlyRevenue","operatingExpenses","existingObligationPayments","repaymentSource")) {
                    var fact=input.confirmation().facts().path(name);var node=canonical.putObject(name);
                    for(String field:java.util.List.of("state","value","period","conflictDescription"))if(fact.has(field))node.set(field,fact.get(field));
                }
                // Numeric representation is normalized to compare exact mathematical values.
                if(!same(canonical,fixture.get("facts")))continue;
                return fixture;
            }
            return null;
        } catch(Unsupported e){throw e;} catch(java.io.IOException e){throw new IllegalStateException("Invalid demo resource",e);}
    }
    private boolean same(JsonNode a,JsonNode b) {
        return a.equals((x,y)->x.isNumber() && y.isNumber()?x.decimalValue().compareTo(y.decimalValue()):x.equals(y)?0:1,b);
    }
}
