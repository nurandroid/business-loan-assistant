package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.*;
import com.nurlan.loanassistant.application.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.http.HttpStatus;

/** Client references are assertions of identity, never new trusted evidence. */
public final class FactConfirmationValidator {
    static final List<String> NAMES=List.of("monthlyRevenue","operatingExpenses","existingObligationPayments","repaymentSource");
    private static final ObjectMapper JSON=new ObjectMapper();
    public record Request(int version,ObjectNode facts,String normalized) {}
    public record Result(ObjectNode facts,List<String> changed) {}

    public Request parse(JsonNode body) {
        return parse(body,false);
    }
    /** Correction references immutable confirmed evidence, including saved USER_EDIT. */
    public Request parseCorrection(JsonNode body) {
        return parse(body,true);
    }
    private Request parse(JsonNode body,boolean correction) {
        fields(body,"expectedDataVersion","facts");
        type(body.get("expectedDataVersion").isIntegralNumber());
        var version=body.get("expectedDataVersion").bigIntegerValue();
        valid(version.signum()>0 && version.bitLength()<32,"expectedDataVersion");
        JsonNode facts=body.get("facts");fields(facts,NAMES.toArray(String[]::new));
        for(String name:NAMES) validateFact(facts.get(name),name,correction);
        ObjectNode normalized=JSON.createObjectNode().put("expectedDataVersion",version.intValueExact());
        normalized.set("facts",normalize(facts));
        return new Request(version.intValueExact(),(ObjectNode)facts.deepCopy(),normalized.toString());
    }
    private void validateFact(JsonNode f,String name,boolean correction) {
        boolean text=name.equals("repaymentSource"),none=text||name.equals("existingObligationPayments");
        if(text) fields(f,"state","value","candidates","conflictDescription");
        else fields(f,"state","value","period","candidates","conflictDescription");
        type(f.get("state").isTextual());String state=f.get("state").textValue();
        valid(Set.of("UNKNOWN","KNOWN","NONE","CONFLICT").contains(state),name);
        value(f.get("value"),text,name);if(!text) period(f.get("period"),name);
        nullableText(f.get("conflictDescription"),512,name);
        if(state.equals("KNOWN")) {
            valid(!f.get("value").isNull() && (text||!f.get("period").isNull()),name);
            if(name.equals("monthlyRevenue")) valid("MONTH".equals(f.path("period").asText()),name);
        } else valid(f.get("value").isNull() && (text||f.get("period").isNull()),name);
        valid(state.equals("CONFLICT") != f.get("conflictDescription").isNull(),name);
        valid(!state.equals("NONE")||none,name);
        JsonNode refs=f.get("candidates");type(refs.isArray());valid(refs.size()<=(correction?17:16),name);
        Set<String> seen=new HashSet<>();
        for(JsonNode c:refs) {
            fields(c,"origin","dataVersion","attemptId","round","quote","submittedValue","period");
            type(c.get("origin").isTextual());
            String origin=c.get("origin").asText();valid(Set.of("SOURCE_TEXT","USER_ANSWER").contains(origin)||(correction&&origin.equals("USER_EDIT")),name);
            type(c.get("dataVersion").isIntegralNumber());
            valid(c.get("dataVersion").bigIntegerValue().signum()>0 && c.get("dataVersion").bigIntegerValue().bitLength()<32,name);
            type(c.get("attemptId").isTextual());referenceUuid(c.get("attemptId").asText(),name);
            type(c.get("round").isNull()||c.get("round").isIntegralNumber());
            valid(!origin.equals("USER_ANSWER")?c.get("round").isNull():c.get("round").isIntegralNumber()&&c.get("round").bigIntegerValue().signum()>0&&c.get("round").bigIntegerValue().compareTo(java.math.BigInteger.valueOf(5))<=0,name);
            if(origin.equals("USER_EDIT"))type(c.get("quote").isNull());
            else {type(c.get("quote").isTextual());safe(c.get("quote").asText(),256,name);}
            JsonNode v=c.get("submittedValue");type(v.isNull()||v.isTextual()||v.isNumber());
            if(v.isTextual()) safe(v.asText(),256,name);if(v.isNumber()) money(v,name);
            period(c.get("period"),name);
            valid(!text||(!v.isNumber()&&c.get("period").isNull()),name);
            valid(!v.isNull()||c.get("period").isNull(),name);
            valid(seen.add(normalize(c).toString()),name);
        }
        boolean incompatible=incompatible(refs,text,none);
        if(state.equals("CONFLICT")) valid(refs.size()>=2&&incompatible,name);
        if(state.equals("UNKNOWN")&&!text) valid(!incompatible,name);
    }
    public void references(Request request,JsonNode proposal) {
        if(proposal==null||proposal.isNull())return;
        for(String name:NAMES) for(JsonNode c:request.facts().path(name).path("candidates")) {
            boolean found=false;
            for(JsonNode saved:proposal.path(name).path("candidates")) if(normalize(c).equals(normalize(saved))) {found=true;break;}
            valid(found,name+".candidates");
        }
    }
    public Result reconcile(Request request,JsonNode proposal,UUID attempt) {
        references(request,proposal);ObjectNode result=request.facts().deepCopy();List<String> changed=new ArrayList<>();
        for(String name:NAMES) {
            ObjectNode f=(ObjectNode)result.get(name);boolean text=name.equals("repaymentSource");String state=f.path("state").asText();
            ArrayNode active=JSON.createArrayNode();
            for(JsonNode c:f.path("candidates")) {
                boolean support=state.equals("KNOWN")?supports(f.get("value"),c.get("submittedValue"))&&(text||f.get("period").equals(c.get("period"))):
                    !state.equals("NONE")||(c.get("submittedValue").isNull()&&c.get("period").isNull());
                if(support)active.add(c.deepCopy());
            }
            f.set("candidates",active);
            if(!normalize(f).equals(normalize(proposal.get(name)))) {
                changed.add(name);ObjectNode edit=JSON.createObjectNode().put("origin","USER_EDIT").put("dataVersion",request.version()).put("attemptId",attempt.toString());
                edit.putNull("round");edit.putNull("quote");edit.set("submittedValue",state.equals("KNOWN")?f.get("value"):NullNode.instance);
                edit.set("period",state.equals("KNOWN")&&!text?f.get("period"):NullNode.instance);active.add(edit);
            }
        }
        return new Result(result,List.copyOf(changed));
    }
    public Result correct(Request request,JsonNode base,UUID attempt) {
        references(request,base);
        ObjectNode result=request.facts().deepCopy();List<String> changed=new ArrayList<>();
        for(String name:NAMES) {
            ObjectNode f=(ObjectNode)result.get(name);String state=f.path("state").asText();boolean text=name.equals("repaymentSource");
            // Legacy confirmations may contain text evidence accepted by the
            // primary validator's case-insensitive support rule. Never rebuild
            // an unchanged saved fact under correction's stricter text semantics.
            if(normalize(f).equals(normalize(base.get(name)))) {
                result.set(name,base.get(name).deepCopy());continue;
            }
            // References were verified against base above. For the exact same
            // KNOWN text value, retain selected evidence already accepted there
            // by primary confirmation (including its case/whitespace support).
            // A changed value/state still uses strict correction filtering.
            boolean inheritedText=text&&state.equals("KNOWN")&&state.equals(base.path(name).path("state").asText())
                &&f.get("value").equals(base.path(name).get("value"));
            ArrayNode evidence=JSON.createArrayNode();
            for(JsonNode c:f.path("candidates")) {
                boolean support=state.equals("KNOWN")?normalize(f.get("value")).equals(normalize(c.get("submittedValue")))&&(text||f.get("period").equals(c.get("period"))):
                    !state.equals("NONE")||(c.get("submittedValue").isNull()&&c.get("period").isNull());
                if(inheritedText||support)evidence.add(c.deepCopy());
            }
            f.set("candidates",evidence);
            if(normalize(f).equals(normalize(base.get(name)))) {
                result.set(name,base.get(name).deepCopy());continue;
            }
            // Old edits remain in ancestors. Only the current edit and up to 16
            // immutable supporting source/answer references enter the next AI input.
            ArrayNode active=JSON.createArrayNode();
            for(JsonNode c:evidence)if(!c.path("origin").asText().equals("USER_EDIT"))active.add(c);
            valid(active.size()<=16,name);
            ObjectNode edit=JSON.createObjectNode().put("origin","USER_EDIT").put("dataVersion",request.version()).put("attemptId",attempt.toString());
            edit.putNull("round");edit.putNull("quote");edit.set("submittedValue",state.equals("KNOWN")?f.get("value"):NullNode.instance);
            edit.set("period",state.equals("KNOWN")&&!text?f.get("period"):NullNode.instance);active.add(edit);f.set("candidates",active);
            // Omitting an inherited audit can rebuild the very same fact. Audit
            // maintenance alone must not supersede materials or claim ownership.
            if(normalize(f).equals(normalize(base.get(name))))result.set(name,base.get(name).deepCopy());
            else changed.add(name);
        }
        return new Result(result,List.copyOf(changed));
    }
    private static boolean supports(JsonNode a,JsonNode b) {
        if(a.isTextual()&&b.isTextual())return a.asText().strip().equalsIgnoreCase(b.asText().strip());
        return normalize(a).equals(normalize(b));
    }
    private static boolean incompatible(JsonNode refs,boolean text,boolean none) {
        for(JsonNode a:refs)for(JsonNode b:refs) {
            JsonNode x=a.get("submittedValue"),y=b.get("submittedValue");
            if(text&&a.get("period").equals(b.get("period"))&&!supports(x,y))return true;
            if(!text&&x.isNumber()&&y.isNumber()&&!a.get("period").isNull()&&a.get("period").equals(b.get("period"))&&x.decimalValue().compareTo(y.decimalValue())!=0)return true;
            if(!text&&none&&x.isNull()&&!a.path("origin").asText().equals("USER_EDIT")&&y.isNumber()&&y.decimalValue().signum()>0&&!b.get("period").isNull())return true;
        }return false;
    }
    /** Canonical comparison only: original strings and request evidence remain untouched. */
    static JsonNode normalize(JsonNode node) {
        if(node.isNumber())return DecimalNode.valueOf(node.decimalValue().stripTrailingZeros());
        if(node.isArray()) {List<JsonNode> values=new ArrayList<>();node.forEach(n->values.add(normalize(n)));values.sort(Comparator.comparing(JsonNode::toString));ArrayNode a=JSON.createArrayNode();values.forEach(a::add);return a;}
        if(node.isObject()) {ObjectNode o=JSON.createObjectNode();TreeSet<String> names=new TreeSet<>();node.fieldNames().forEachRemaining(names::add);for(String name:names){JsonNode v=node.get(name);o.set(name,name.equals("attemptId")&&v.isTextual()?TextNode.valueOf(UUID.fromString(v.asText()).toString()):normalize(v));}return o;}
        return node;
    }
    private void value(JsonNode n,boolean text,String field) {type(n.isNull()||(text?n.isTextual():n.isNumber()));if(n.isTextual())safe(n.asText(),256,field);if(n.isNumber())money(n,field);}
    private void money(JsonNode n,String field) {BigDecimal v=n.decimalValue();valid(v.signum()>=0&&v.stripTrailingZeros().scale()<=2,field);}
    private void period(JsonNode n,String field) {type(n.isNull()||n.isTextual());valid(n.isNull()||Set.of("MONTH","YEAR").contains(n.asText()),field);}
    private void nullableText(JsonNode n,int max,String field) {type(n.isNull()||n.isTextual());if(n.isTextual())safe(n.asText(),max,field);}
    private void safe(String s,int max,String field) {valid(!s.isBlank()&&s.length()<=max,field);for(int i=0;i<s.length();i++){char c=s.charAt(i);valid(c!=0,field);if(Character.isHighSurrogate(c))valid(++i<s.length()&&Character.isLowSurrogate(s.charAt(i)),field);else valid(!Character.isLowSurrogate(c),field);}}
    private void referenceUuid(String s,String field) {valid(s.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"),field);}
    private static void fields(JsonNode n,String... names) {type(n!=null&&n.isObject()&&n.size()==names.length);for(String name:names)type(n.has(name));}
    private static void type(boolean ok) {if(!ok)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","Request is invalid");}
    private static void valid(boolean ok,String field) {if(!ok)throw new ApiException(HttpStatus.BAD_REQUEST,new ApiError("VALIDATION_FAILED","Request validation failed",List.of(new ApiError.FieldError(field,"Invalid confirmation value or reference"))));}
}
