package com.nurlan.loanassistant.ai;

import java.time.Duration;
import okhttp3.EventListener;
import com.fasterxml.jackson.databind.ObjectMapper;

public final class OpenAiAnalysisAdapter implements AnalysisAdapter {
    /** v2 removes only the unsupported uniqueItems keywords; duplicate refs stay rejected in Java. */
    public static final String SCHEMA_VERSION = "v2";
    static final String SCHEMA_RESOURCE = "credit-analysis-schema-v2.json";
    private final OpenAiExtractionCall call;
    public OpenAiAnalysisAdapter(String key) {this(key,"https://api.openai.com/v1",Duration.ofSeconds(12),Duration.ofSeconds(25),EventListener.NONE);}
    private OpenAiAnalysisAdapter(String key,String url,Duration attempt,Duration operation,EventListener events) {
        call=new OpenAiExtractionCall(key,url,attempt,operation,events,"credit-analysis-instruction-v1.txt",
            "v1",SCHEMA_VERSION,SCHEMA_RESOURCE,"credit_analysis_v1",32768);
    }
    static OpenAiAnalysisAdapter forLocalTests(String url,Duration attempt,Duration operation,EventListener events) {
        OpenAiExtractionCall.validateTestEndpoint(url,attempt,operation);
        return new OpenAiAnalysisAdapter(OpenAiExtractionCall.TEST_KEY,url,attempt,operation,events);
    }
    public AnalysisResult analyze(AnalysisInput input) {
        String wire;try {wire=new ObjectMapper().writeValueAsString(input);}
        catch(java.io.IOException e) {throw new IllegalArgumentException("Invalid analysis input");}
        try {return call.execute(wire,(text,metadata)->AnalysisResponseValidator.validate(text,input,metadata));}
        catch(ExtractionException e) {
            if(e.kind()==ExtractionException.Kind.INCOMPLETE) throw new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,e.metadata(),true);
            throw e;
        }
    }
}
