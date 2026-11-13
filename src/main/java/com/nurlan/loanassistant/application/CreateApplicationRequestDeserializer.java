package com.nurlan.loanassistant.application;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.Set;

public class CreateApplicationRequestDeserializer extends JsonDeserializer<CreateApplicationRequest> {
    private static final Set<String> FIELDS = Set.of("businessName", "industry",
            "businessAgeMonths", "requestedAmount", "termMonths", "loanPurpose", "businessDescription");

    @Override
    public CreateApplicationRequest deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        JsonNode root = parser.getCodec().readTree(parser);
        if (!root.isObject()) throw JsonMappingException.from(parser, "Expected an object");
        var names = root.fieldNames();
        while (names.hasNext()) {
            if (!FIELDS.contains(names.next())) throw JsonMappingException.from(parser, "Unknown property");
        }
        for (String field : FIELDS) {
            JsonNode value = root.get(field);
            if (value == null || value.isNull()) continue;
            boolean valid = switch (field) {
                case "businessAgeMonths", "termMonths" -> value.isIntegralNumber() && value.canConvertToInt();
                case "requestedAmount" -> value.isNumber();
                default -> value.isTextual();
            };
            if (!valid) throw JsonMappingException.from(parser, "Invalid property type");
        }
        return new CreateApplicationRequest(string(root, "businessName"), string(root, "industry"),
                integer(root, "businessAgeMonths"), present(root, "requestedAmount")
                ? root.get("requestedAmount").decimalValue() : null, integer(root, "termMonths"),
                string(root, "loanPurpose"), string(root, "businessDescription"));
    }

    private boolean present(JsonNode root, String name) { return root.hasNonNull(name); }
    private String string(JsonNode root, String name) { return present(root, name) ? root.get(name).textValue() : null; }
    private Integer integer(JsonNode root, String name) { return present(root, name) ? root.get(name).intValue() : null; }
}
