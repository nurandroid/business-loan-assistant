package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import java.util.*;

/** Structural and evidence-binding checks; these do not establish semantic correctness. */
public final class AnalysisResponseValidator {
    public static final List<String> REFS=List.of(
        "/application/businessName","/application/industry","/application/businessAgeMonths",
        "/application/requestedAmount","/application/termMonths","/application/loanPurpose",
        "/application/businessDescription","/confirmation/facts/monthlyRevenue",
        "/confirmation/facts/operatingExpenses","/confirmation/facts/existingObligationPayments",
        "/confirmation/facts/repaymentSource","/loanTerms","/repaymentPlan");
    private static final ObjectMapper JSON=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private AnalysisResponseValidator() {}
    public static AnalysisResult validate(String wire,AnalysisInput input,ExtractionMetadata metadata) {
        try {
            require(wire!=null && wire.length()<=65536);
            var root=JSON.readTree(wire);fields(root,"capacityExceeded","report");
            require(root.get("capacityExceeded").isBoolean() && !root.get("capacityExceeded").booleanValue());
            validateReport(root.get("report"),input);
            return new AnalysisResult(JSON.treeToValue(root.get("report"),AnalysisReport.class),metadata);
        } catch(Exception e) {throw new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,metadata,true);}
    }
    public static AnalysisReport check(AnalysisReport report,AnalysisInput input,ExtractionMetadata metadata) {
        try {validateReport(JSON.valueToTree(report),input);return report;}
        catch(RuntimeException e) {throw new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,metadata,true);}
    }
    private static void validateReport(JsonNode r,AnalysisInput input) {
        fields(r,"verdict","summary","rationale","positiveFactors","riskFactors","contradictions","missingInformation","stopFactors","limitations");
        require(r.get("verdict").isTextual());
        var verdict=AnalysisReport.Verdict.valueOf(r.get("verdict").textValue());
        text(r.get("summary"),1500);text(r.get("rationale"),2000);
        for(String name:List.of("positiveFactors","riskFactors","contradictions","missingInformation")) {
            array(r.get(name),0,8);for(var f:r.get(name)) {fields(f,"text","inputRefs");text(f.get("text"),768);refs(f.get("inputRefs"));}
        }
        var stops=r.get("stopFactors");array(stops,0,2);var kinds=new HashSet<String>();
        for(var stop:stops) {
            fields(stop,"kind","text","inputRefs");text(stop.get("text"),1000);var refs=refs(stop.get("inputRefs"));
            require(stop.get("kind").isTextual() && kinds.add(stop.get("kind").textValue()));
            var kind=AnalysisReport.StopKind.valueOf(stop.get("kind").textValue());
            if(kind==AnalysisReport.StopKind.PERSONAL_CONSUMER_PURPOSE) require(refs.contains("/application/loanPurpose"));
            else {
                require(refs.containsAll(List.of("/application/requestedAmount","/confirmation/facts/monthlyRevenue",
                    "/confirmation/facts/repaymentSource","/loanTerms","/repaymentPlan")));
                require("KNOWN".equals(input.confirmation().facts().path("monthlyRevenue").path("state").asText()));
                require(Set.of("KNOWN","NONE").contains(input.confirmation().facts().path("repaymentSource").path("state").asText()));
            }
        }
        require((verdict==AnalysisReport.Verdict.NOT_RECOMMENDED)==!stops.isEmpty());
        for(String name:List.of("monthlyRevenue","operatingExpenses","existingObligationPayments","repaymentSource")) {
            String state=input.confirmation().facts().path(name).path("state").asText();
            if(Set.of("UNKNOWN","CONFLICT").contains(state)) {
                require(verdict!=AnalysisReport.Verdict.RECOMMEND_FOR_REVIEW);
                String target="UNKNOWN".equals(state)?"missingInformation":"contradictions";
                boolean found=false;for(var f:r.get(target)) if(refs(f.get("inputRefs")).contains("/confirmation/facts/"+name)) found=true;
                require(found);
            }
        }
        if(verdict==AnalysisReport.Verdict.RECOMMEND_FOR_REVIEW) require(r.get("contradictions").isEmpty() && r.get("missingInformation").isEmpty());
        if(verdict==AnalysisReport.Verdict.INSUFFICIENT_INFORMATION) require(!r.get("contradictions").isEmpty() || !r.get("missingInformation").isEmpty());
        array(r.get("limitations"),1,5);for(var s:r.get("limitations")) text(s,512);
    }
    private static Set<String> refs(JsonNode n) {
        array(n,1,13);var set=new HashSet<String>();
        for(var ref:n) require(ref.isTextual() && REFS.contains(ref.textValue()) && set.add(ref.textValue()));
        return set;
    }
    private static void array(JsonNode n,int min,int max) {require(n!=null && n.isArray() && n.size()>=min && n.size()<=max);}
    private static void fields(JsonNode n,String... names) {require(n!=null && n.isObject() && n.size()==names.length);for(String name:names)require(n.has(name));}
    private static void text(JsonNode n,int max) {
        require(n!=null && n.isTextual());String s=n.textValue();require(!s.isBlank() && s.length()<=max);
        for(int i=0;i<s.length();i++) {char c=s.charAt(i);require(c!=0);if(Character.isHighSurrogate(c))require(++i<s.length() && Character.isLowSurrogate(s.charAt(i)));else require(!Character.isLowSurrogate(c));}
    }
    private static void require(boolean b) {if(!b)throw new IllegalArgumentException("Invalid analysis report");}
}
