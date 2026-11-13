package com.nurlan.loanassistant.application;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigInteger;

public class UpdateApplicationRequestDeserializer extends JsonDeserializer<UpdateApplicationRequest> {
    @Override
    public UpdateApplicationRequest deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        JsonNode root = parser.getCodec().readTree(parser);
        if (!root.isObject()) throw JsonMappingException.from(parser, "Expected an object");
        ObjectNode fields = (ObjectNode) root;
        JsonNode version = fields.remove("expectedDataVersion");
        if (version != null && !version.isNull() && !version.isIntegralNumber())
            throw JsonMappingException.from(parser, "Expected integer version");
        BigInteger expected = version == null || version.isNull() ? null : version.bigIntegerValue();
        // Reuse the exact TASK-004 field/type/decimal parser.
        CreateApplicationRequest input = parser.getCodec().treeToValue(fields, CreateApplicationRequest.class);
        return new UpdateApplicationRequest(input, expected);
    }
}
