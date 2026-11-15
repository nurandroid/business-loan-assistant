package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.nurlan.loanassistant.application.ApiException;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FactConfirmationValidatorTest {
    final ObjectMapper json=new ObjectMapper();final FactConfirmationValidator validator=new FactConfirmationValidator();
    final UUID attempt=UUID.randomUUID();
    ObjectNode request() {
        ObjectNode facts=json.createObjectNode();for(String n:FactConfirmationValidator.NAMES){ObjectNode f=facts.putObject(n).put("state","UNKNOWN").putNull("value").putNull("conflictDescription");if(!n.equals("repaymentSource"))f.putNull("period");f.putArray("candidates");}
        return json.createObjectNode().put("expectedDataVersion",1).set("facts",facts);
    }
    ObjectNode revenue(ObjectNode r){return (ObjectNode)r.path("facts").path("monthlyRevenue");}
    ObjectNode candidate(int value,String quote) {return json.createObjectNode().put("origin","SOURCE_TEXT").put("dataVersion",1).put("attemptId",attempt.toString()).putNull("round").put("quote",quote).put("submittedValue",value).put("period","MONTH");}
    void invalid(ObjectNode r){assertThatThrownBy(()->validator.parse(r)).isInstanceOf(ApiException.class).satisfies(e->assertThat(((ApiException)e).error().code()).isEqualTo("VALIDATION_FAILED"));}
    @Test void manualKnownZeroNoneAndUnknownAreDistinct() {
        var r=request();var original=r.path("facts").deepCopy();revenue(r).put("state","KNOWN").put("value",0).put("period","MONTH");
        ((ObjectNode)r.path("facts").path("existingObligationPayments")).put("state","NONE");
        var result=validator.reconcile(validator.parse(r),original,attempt);assertThat(result.changed()).containsExactly("monthlyRevenue","existingObligationPayments");
        assertThat(result.facts().path("monthlyRevenue").path("candidates").get(0).path("submittedValue").intValue()).isZero();
        assertThat(result.facts().path("existingObligationPayments").path("candidates").get(0).path("submittedValue").isNull()).isTrue();
        assertThat(result.facts().path("repaymentSource").path("candidates")).isEmpty();
    }
    @Test void canonicalComparisonDoesNotRewriteOriginalTextOrEvidence() {
        var r=request();var f=(ObjectNode)r.path("facts").path("repaymentSource");f.put("state","KNOWN").put("value"," Business ");
        ObjectNode c=candidate(1,"Original quote");c.put("submittedValue","business").putNull("period");((ArrayNode)f.path("candidates")).add(c);
        var original=r.path("facts").deepCopy();f.put("value","BUSINESS");var result=validator.reconcile(validator.parse(r),original,attempt);
        assertThat(result.changed()).containsExactly("repaymentSource");assertThat(result.facts().path("repaymentSource").path("value").asText()).isEqualTo("BUSINESS");
        assertThat(result.facts().path("repaymentSource").path("candidates").get(0).path("quote").asText()).isEqualTo("Original quote");
    }
    @Test void normalizationIgnoresScaleOrderAndUuidCaseButNotStrings() {
        var r=request();var f=revenue(r);f.put("state","CONFLICT").put("conflictDescription","Different monthly values");f.withArray("candidates").add(candidate(900000,"first")).add(candidate(700000,"second"));
        var before=validator.parse(r);var array=f.withArray("candidates");var first=array.remove(0);array.add(first);((ObjectNode)first).put("submittedValue",new BigDecimal("900000.00")).put("attemptId",attempt.toString().toUpperCase(Locale.ROOT));
        assertThat(validator.parse(r).normalized()).isEqualTo(before.normalized());
        f.put("conflictDescription"," Different monthly values");assertThat(validator.parse(r).normalized()).isNotEqualTo(before.normalized());
        array.add(first.deepCopy());invalid(r);
    }
    @Test void conflictsMustUseIncompatibleClaimsAndCannotBecomeUnknownWithSameClaims() {
        var r=request();var f=revenue(r);f.put("state","CONFLICT").put("conflictDescription","conflict");f.withArray("candidates").add(candidate(1,"a")).add(candidate(1,"b"));invalid(r);
        ((ObjectNode)f.path("candidates").get(1)).put("submittedValue",2);validator.parse(r);
        f.put("state","UNKNOWN").putNull("conflictDescription");invalid(r);
    }
    @Test void referencesRequireExactFactPoolAndSubmittedJsonType() {
        var r=request();revenue(r).withArray("candidates").add(candidate(1,"quote"));var proposal=r.path("facts").deepCopy();
        var c=(ObjectNode)revenue(r).path("candidates").get(0);c.put("submittedValue","1");
        assertThatThrownBy(()->validator.references(validator.parse(r),proposal)).isInstanceOf(ApiException.class);
        c.put("submittedValue",1).put("quote"," quote");assertThatThrownBy(()->validator.references(validator.parse(r),proposal)).isInstanceOf(ApiException.class);
        c.put("quote","quote").put("attemptId",UUID.randomUUID().toString());assertThatThrownBy(()->validator.references(validator.parse(r),proposal)).isInstanceOf(ApiException.class);
    }
    @Test void boundsUnicodeMoneyPeriodsAndClientEdits() {
        for(String text:List.of("x".repeat(257),"😀".repeat(129),"\u0000","\uD800"," ")) {var r=request();((ObjectNode)r.path("facts").path("repaymentSource")).put("state","KNOWN").put("value",text);invalid(r);}
        for(String amount:List.of("-1","1.001")){var r=request();revenue(r).put("state","KNOWN").put("value",new BigDecimal(amount)).put("period","MONTH");invalid(r);}
        var r=request();revenue(r).put("state","KNOWN").put("value",1).put("period","YEAR");invalid(r);
        r=request();for(int i=0;i<17;i++)revenue(r).withArray("candidates").add(candidate(i,"quote"+i));invalid(r);
        r=request();revenue(r).withArray("candidates").add(candidate(1,"quote").put("origin","USER_EDIT"));invalid(r);
    }
    @Test void fullReferenceCapacityAllowsOneAdditionalServerEdit() {
        var r=request();var f=revenue(r);f.put("state","CONFLICT").put("conflictDescription","conflict");
        for(int i=0;i<16;i++)f.withArray("candidates").add(candidate(i,"quote"+i));
        var original=r.path("facts").deepCopy();f.put("conflictDescription","reviewed conflict");
        var result=validator.reconcile(validator.parse(r),original,attempt);
        assertThat(result.facts().path("monthlyRevenue").path("candidates")).hasSize(17);
        assertThat(result.changed()).containsExactly("monthlyRevenue");
    }
}
