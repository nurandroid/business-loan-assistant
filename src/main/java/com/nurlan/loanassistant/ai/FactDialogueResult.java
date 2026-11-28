package com.nurlan.loanassistant.ai;
public record FactDialogueResult(FactModelResult result,ExtractionMetadata metadata) {
    /** Revalidate any server-supplied adapter, including DEMO and test replacements. */
    public FactDialogueResult validated(FactDialogueInput input) {
        try {
            var json=new com.fasterxml.jackson.databind.ObjectMapper();
            var node=json.valueToTree(result);
            for(String name:java.util.List.of("monthlyRevenue","operatingExpenses","existingObligationPayments","repaymentSource")) {
                for(var candidate:node.path("facts").path(name).path("candidates")) {
                    if(!input.attemptId().toString().equals(candidate.path("attemptId").asText()) || input.dataVersion()!=candidate.path("dataVersion").asInt())
                        throw ExtractionException.invalidDialogue(metadata,DialogueValidationReason.TRUSTED_LINK);
                    ((com.fasterxml.jackson.databind.node.ObjectNode)candidate).remove(java.util.List.of("attemptId","dataVersion"));
                }
            }
            var wire=json.createObjectNode().put("capacityExceeded",false);
            if(input.contract()==FactDialogueContract.FACTS_ONLY) {
                // V12 contract: any question or readiness a replacement adapter produced is not part of the response.
                var factsOnly=json.createObjectNode();
                factsOnly.set("facts",node.path("facts"));
                wire.set("result",factsOnly);
            } else wire.set("result",node);
            return FactDialogueResponseValidator.validate(wire.toString(),input,metadata);
        } catch(ExtractionException safe) {throw safe;}
        catch(RuntimeException ex) {throw ExtractionException.invalidDialogue(metadata,DialogueValidationReason.UNCLASSIFIED);}
    }
}
