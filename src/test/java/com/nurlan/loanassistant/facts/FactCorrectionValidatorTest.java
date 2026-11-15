package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.nurlan.loanassistant.application.ApiException;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FactCorrectionValidatorTest {
    final FactConfirmationValidator validator=new FactConfirmationValidator();
    final FactConfirmationValidatorTest fixture=new FactConfirmationValidatorTest();
    ObjectNode request(JsonNode facts){return fixture.json.createObjectNode().put("expectedDataVersion",1).set("facts",facts.deepCopy());}
    ObjectNode primaryTextBase(String source,String confirmed) {
        var r=fixture.request();var f=(ObjectNode)r.path("facts").path("repaymentSource");f.put("state","KNOWN").put("value",source);
        f.withArray("candidates").add(fixture.candidate(1,"source").put("submittedValue",source).putNull("period"));
        var proposal=r.path("facts").deepCopy();f.put("value",confirmed);
        var base=validator.reconcile(validator.parse(r),proposal,fixture.attempt).facts();
        assertThat(base.path("repaymentSource").path("candidates")).hasSize(2);return base;
    }
    ObjectNode omitTextAudit(JsonNode base) {
        var r=request(base);var f=(ObjectNode)r.path("facts").path("repaymentSource");
        var refs=fixture.json.createArrayNode();for(JsonNode c:f.path("candidates"))if(!c.path("origin").asText().equals("USER_EDIT"))refs.add(c.deepCopy());
        f.set("candidates",refs);return r;
    }
    void inheritedTextNoOp(String source,String confirmed) {
        var base=primaryTextBase(source,confirmed);var result=validator.correct(validator.parseCorrection(omitTextAudit(base)),base,fixture.attempt);
        assertThat(result.facts()).isEqualTo(base);assertThat(result.changed()).isEmpty();
    }
    @Test void omittedTextAuditPreservesAcceptedCaseDifferentSource(){inheritedTextNoOp("business","BUSINESS");}
    @Test void omittedTextAuditPreservesAcceptedWhitespaceDifferentSource(){inheritedTextNoOp(" business ","BUSINESS");inheritedTextNoOp("business"," BUSINESS ");}
    @Test void mixedCorrectionCopiesInheritedTextEvidenceAndAudit() {
        for(String source:List.of("business"," business ")) {
            var base=primaryTextBase(source,"BUSINESS");var r=omitTextAudit(base);
            ((ObjectNode)r.path("facts").path("operatingExpenses")).put("state","KNOWN").put("value",10).put("period","MONTH");
            var result=validator.correct(validator.parseCorrection(r),base,fixture.attempt);
            assertThat(result.changed()).containsExactly("operatingExpenses");assertThat(result.facts().get("repaymentSource")).isEqualTo(base.get("repaymentSource"));
        }
    }
    @Test void inheritedTextCompatibilityDoesNotHideRemovalOrChangeStringMeaning() {
        var base=primaryTextBase("business","BUSINESS");var removed=omitTextAudit(base);((ObjectNode)removed.path("facts").path("repaymentSource")).putArray("candidates");
        var result=validator.correct(validator.parseCorrection(removed),base,fixture.attempt);assertThat(result.changed()).containsExactly("repaymentSource");assertThat(result.facts().path("repaymentSource").path("candidates")).hasSize(1);
        for(String value:List.of("business"," BUSINESS","BUSINESS ","other")) {
            var r=omitTextAudit(base);((ObjectNode)r.path("facts").path("repaymentSource")).put("value",value);
            result=validator.correct(validator.parseCorrection(r),base,fixture.attempt);
            assertThat(result.changed()).containsExactly("repaymentSource");assertThat(result.facts().path("repaymentSource").path("value").asText()).isEqualTo(value);
            assertThat(result.facts().path("repaymentSource").path("candidates")).hasSize(value.equals("business")?2:1);
        }
        for(String state:List.of("UNKNOWN","NONE")) {
            var r=omitTextAudit(base);((ObjectNode)r.path("facts").path("repaymentSource")).put("state",state).putNull("value");
            assertThat(validator.correct(validator.parseCorrection(r),base,fixture.attempt).changed()).containsExactly("repaymentSource");
        }
    }
    @Test void compatibilityRequiresKnownUnchangedValueAndExactImmutableReference() {
        var base=primaryTextBase("business","BUSINESS");var forged=omitTextAudit(base);
        ((ObjectNode)forged.path("facts").path("repaymentSource").path("candidates").get(0)).put("submittedValue","BUSINESS");
        assertThatThrownBy(()->validator.correct(validator.parseCorrection(forged),base,fixture.attempt)).isInstanceOf(ApiException.class);
        var unknown=fixture.request();((ObjectNode)unknown.path("facts").path("repaymentSource")).withArray("candidates").add(base.path("repaymentSource").path("candidates").get(0));
        var r=unknown.deepCopy();((ObjectNode)r.path("facts").path("repaymentSource")).put("state","KNOWN").put("value","BUSINESS");
        var result=validator.correct(validator.parseCorrection(r),unknown.path("facts"),fixture.attempt);
        assertThat(result.changed()).containsExactly("repaymentSource");assertThat(result.facts().path("repaymentSource").path("candidates")).hasSize(1);
    }
    ObjectNode auditBase(boolean source,String amount) {
        var base=(ObjectNode)fixture.request().path("facts");var f=(ObjectNode)base.path("monthlyRevenue");
        f.put("state","KNOWN").put("value",new BigDecimal(amount)).put("period","MONTH");
        if(source)f.withArray("candidates").add(fixture.candidate(100,"source").put("submittedValue",new BigDecimal(amount)));
        f.withArray("candidates").add(fixture.candidate(100,"audit").put("origin","USER_EDIT").putNull("quote").put("submittedValue",new BigDecimal(amount)));
        return base;
    }
    ObjectNode withoutAudit(JsonNode base) {
        var r=request(base);var f=(ObjectNode)r.path("facts").path("monthlyRevenue");
        var selected=fixture.json.createArrayNode();for(JsonNode c:f.path("candidates"))if(!c.path("origin").asText().equals("USER_EDIT"))selected.add(c.deepCopy());
        f.set("candidates",selected);return r;
    }
    void omittedAuditNoOp(boolean source) {
        var base=auditBase(source,"100");var r=withoutAudit(base);fixture.revenue(r).put("value",new BigDecimal("100.00"));
        var result=validator.correct(validator.parseCorrection(r),base,fixture.attempt);
        assertThat(result.changed()).isEmpty();assertThat(result.facts()).isEqualTo(base);
    }
    @Test void omittedAuditWithSupportingSourceIsMaterialNoOp(){omittedAuditNoOp(true);}
    @Test void omittedOnlyAuditIsMaterialNoOp(){omittedAuditNoOp(false);}
    @Test void mixedCorrectionCopiesOmittedAuditAndExactLargeUnchangedFact() {
        for(boolean source:List.of(false,true)) {
            var base=auditBase(source,"9007199254740993.27");var r=withoutAudit(base);
            ((ObjectNode)r.path("facts").path("operatingExpenses")).put("state","KNOWN").put("value",50).put("period","YEAR");
            var result=validator.correct(validator.parseCorrection(r),base,fixture.attempt);
            assertThat(result.changed()).containsExactly("operatingExpenses");assertThat(result.facts().get("monthlyRevenue")).isEqualTo(base.get("monthlyRevenue"));
            assertThat(result.facts().path("monthlyRevenue").path("value").decimalValue()).isEqualByComparingTo("9007199254740993.27");
        }
    }
    @Test void inheritedEditAndUnchangedFactAreCopiedExactlyAndActiveAuditIsBounded() {
        var initial=fixture.request();var original=initial.path("facts").deepCopy();
        fixture.revenue(initial).put("state","KNOWN").put("value",new BigDecimal("9007199254740993.27")).put("period","MONTH");
        var base=validator.reconcile(validator.parse(initial),original,fixture.attempt).facts();
        var r=request(base);((ObjectNode)r.path("facts").path("operatingExpenses")).put("state","KNOWN").put("value",10).put("period","YEAR");
        var result=validator.correct(validator.parseCorrection(r),base,fixture.attempt);
        assertThat(result.changed()).containsExactly("operatingExpenses");assertThat(result.facts().get("monthlyRevenue")).isEqualTo(base.get("monthlyRevenue"));
        assertThat(result.facts().path("monthlyRevenue").path("value").decimalValue()).isEqualByComparingTo("9007199254740993.27");
        for(int i=0;i<40;i++) {
            r=request(base);fixture.revenue(r).put("value",i);
            base=validator.correct(validator.parseCorrection(r),base,fixture.attempt).facts();
            assertThat(base.path("monthlyRevenue").path("candidates")).hasSize(1);
        }
        var forged=request(base);((ObjectNode)forged.path("facts").path("monthlyRevenue").path("candidates").get(0)).put("submittedValue",999);
        final var pool=base;
        assertThatThrownBy(()->validator.correct(validator.parseCorrection(forged),pool,fixture.attempt)).isInstanceOf(ApiException.class);
    }
    @Test void scaleAndOrderAreNoOpButPeriodConflictAndEvidenceChangesAreEdits() {
        var r=fixture.request();var f=fixture.revenue(r);f.put("state","CONFLICT").put("conflictDescription","Different");
        f.withArray("candidates").add(fixture.candidate(1,"one")).add(fixture.candidate(2,"two"));var base=r.path("facts").deepCopy();
        var first=f.withArray("candidates").remove(0);((ObjectNode)first).put("submittedValue",new BigDecimal("1.00"));f.withArray("candidates").add(first);
        assertThat(validator.correct(validator.parseCorrection(r),base,fixture.attempt).changed()).isEmpty();
        f.put("conflictDescription"," Different");assertThat(validator.correct(validator.parseCorrection(r),base,fixture.attempt).changed()).containsExactly("monthlyRevenue");
        r=fixture.request();var expenses=(ObjectNode)r.path("facts").path("operatingExpenses");expenses.put("state","KNOWN").put("value",0).put("period","MONTH");
        expenses.withArray("candidates").add(fixture.candidate(0,"one")).add(fixture.candidate(0,"two"));base=r.path("facts").deepCopy();
        expenses.withArray("candidates").remove(0);assertThat(validator.correct(validator.parseCorrection(r),base,fixture.attempt).changed()).containsExactly("operatingExpenses");
        r=request(base);((ObjectNode)r.path("facts").path("operatingExpenses")).put("period","YEAR");
        assertThat(validator.correct(validator.parseCorrection(r),base,fixture.attempt).changed()).containsExactly("operatingExpenses");
    }
    @Test void unknownNoneAndKnownZeroAndTextWhitespaceRemainDistinct() {
        var base=fixture.request().path("facts");
        for(String state:List.of("NONE","KNOWN","UNKNOWN")) {
            var r=request(base);var f=(ObjectNode)r.path("facts").path("existingObligationPayments");f.put("state",state);
            if(state.equals("KNOWN"))f.put("value",0).put("period","MONTH");else f.putNull("value").putNull("period");
            var result=validator.correct(validator.parseCorrection(r),base,fixture.attempt);assertThat(result.changed()).containsExactly("existingObligationPayments");base=result.facts();
        }
        var r=request(base);((ObjectNode)r.path("facts").path("repaymentSource")).put("state","KNOWN").put("value","Business");
        base=validator.correct(validator.parseCorrection(r),base,fixture.attempt).facts();
        r=request(base);((ObjectNode)r.path("facts").path("repaymentSource")).put("value"," Business");
        assertThat(validator.correct(validator.parseCorrection(r),base,fixture.attempt).changed()).containsExactly("repaymentSource");
    }
    @Test void unchangedLegacyTextSupportIsNeverRebuiltAndUnknownEditIsNotNoneEvidence() {
        var r=fixture.request();var f=(ObjectNode)r.path("facts").path("repaymentSource");f.put("state","KNOWN").put("value","Business");
        f.withArray("candidates").add(fixture.candidate(1,"original").put("submittedValue","business").putNull("period"));
        var proposal=r.path("facts").deepCopy();f.put("value","BUSINESS");var base=validator.reconcile(validator.parse(r),proposal,fixture.attempt).facts();
        var result=validator.correct(validator.parseCorrection(request(base)),base,fixture.attempt);assertThat(result.changed()).isEmpty();assertThat(result.facts()).isEqualTo(base);
        r=fixture.request();var obligations=(ObjectNode)r.path("facts").path("existingObligationPayments");obligations.withArray("candidates").add(fixture.candidate(5,"payment"));
        // Build a valid old UNKNOWN fact whose USER_EDIT carries no submitted claim.
        obligations.withArray("candidates").add(fixture.candidate(1,"edit").put("origin","USER_EDIT").putNull("quote").putNull("submittedValue").putNull("period"));
        base=r.path("facts").deepCopy();assertThat(validator.correct(validator.parseCorrection(r),base,fixture.attempt).changed()).isEmpty();
    }
}
