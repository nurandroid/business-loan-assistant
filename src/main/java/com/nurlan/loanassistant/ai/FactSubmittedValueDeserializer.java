package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import java.io.IOException;

/** Keep stored union amounts exact when reconstructing JSONB results. */
public final class FactSubmittedValueDeserializer extends JsonDeserializer<Object> {
    @Override public Object deserialize(JsonParser p, DeserializationContext context) throws IOException {
        if(p.currentToken()==JsonToken.VALUE_STRING) return p.getText();
        if(p.currentToken()==JsonToken.VALUE_NUMBER_INT || p.currentToken()==JsonToken.VALUE_NUMBER_FLOAT) return p.getDecimalValue();
        if(p.currentToken()==JsonToken.VALUE_NULL) return null;
        return context.handleUnexpectedToken(Object.class,p);
    }
}
