package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.nurlan.loanassistant.application.CreateApplicationRequest;
import com.nurlan.loanassistant.credit.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AnalysisResponseValidatorTest {
    static final ObjectMapper JSON=new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    static JsonNode fixtures()throws Exception {try(var in=AnalysisResponseValidatorTest.class.getResourceAsStream("/ai/credit-analysis-demo-v1.json")){return JSON.readTree(in);}}
    static AnalysisInput input(JsonNode fixture)throws Exception {
        var terms=JSON.treeToValue(fixture.get("loanTerms"),LoanTerms.class);
        var app=JSON.treeToValue(fixture.get("application"),CreateApplicationRequest.class);
        return new AnalysisInput(app,new AnalysisInput.Confirmation(UUID.randomUUID(),UUID.randomUUID(),1,0,"2026-11-15T00:00:00Z",fixture.get("facts").deepCopy()),terms,new AnnuityCalculator().calculate(app.requestedAmount(),app.termMonths(),terms));
    }
    @Test void allPreparedCasesThreeVerdictsAndAgeRules()throws Exception {
        var verdicts=new HashSet<AnalysisReport.Verdict>();var demo=new DemoAnalysisAdapter();
        for(var fixture:fixtures()) {
            var input=input(fixture);var result=demo.analyze(input);verdicts.add(result.report().verdict());
            assertThat(AnalysisResponseValidator.check(result.report(),input,result.metadata())).isEqualTo(result.report());
            if(input.application().businessAgeMonths()<6)assertThat(result.report().verdict()).isEqualTo(AnalysisReport.Verdict.RECOMMEND_FOR_REVIEW);
        }
        assertThat(verdicts).containsExactlyInAnyOrder(AnalysisReport.Verdict.values());
        var unknown=input(fixtures().get(0));var app=unknown.application();
        var unsupported=new AnalysisInput(new CreateApplicationRequest("Other",app.industry(),app.businessAgeMonths(),app.requestedAmount(),app.termMonths(),app.loanPurpose(),app.businessDescription()),unknown.confirmation(),unknown.loanTerms(),unknown.repaymentPlan());
        assertThatThrownBy(()->demo.analyze(unsupported)).isInstanceOf(DemoAnalysisAdapter.Unsupported.class);
    }
    @Test void strictShapeOriginalUnicodeBoundsAndReferences()throws Exception {
        var fixture=fixtures().get(0);var input=input(fixture);String good=fixture.get("wire").toString();
        var mutations=new ArrayList<String>(List.of("{}",good+" {}",good.replace("\"capacityExceeded\":false","\"capacityExceeded\":false,\"capacityExceeded\":false"),"{\"capacityExceeded\":true,\"report\":null}"," ".repeat(65537)));
        for(String value:List.of("", " ","a".repeat(1501),"\u0000","\ud800","\udc00")) {
            ObjectNode wire=fixture.get("wire").deepCopy();((ObjectNode)wire.get("report")).put("summary",value);mutations.add(wire.toString());
        }
        ObjectNode extra=fixture.get("wire").deepCopy();((ObjectNode)extra.get("report")).put("score",99);mutations.add(extra.toString());
        ObjectNode bad=fixture.get("wire").deepCopy();((ObjectNode)bad.path("report").path("positiveFactors").get(0)).set("inputRefs",JSON.valueToTree(List.of("/secret")));mutations.add(bad.toString());
        ObjectNode duplicate=fixture.get("wire").deepCopy();((ObjectNode)duplicate.path("report").path("positiveFactors").get(0)).set("inputRefs",JSON.valueToTree(List.of("/loanTerms","/loanTerms")));mutations.add(duplicate.toString());
        for(String wire:mutations) assertThatThrownBy(()->AnalysisResponseValidator.validate(wire,input,null)).isInstanceOf(ExtractionException.class);
        ObjectNode valid=fixture.get("wire").deepCopy();((ObjectNode)valid.get("report")).put("summary","🙂".repeat(750));
        assertThat(AnalysisResponseValidator.validate(valid.toString(),input,null).report().summary().length()).isEqualTo(1500);
    }
    @Test void bakeryFixtureRequiresExactApplicationFactsAndTerms()throws Exception {
        JsonNode bakery=null;for(var f:fixtures())if(f.path("name").asText().equals("task021-bakery-reviewed"))bakery=f;
        assertThat(bakery).isNotNull();var demo=new DemoAnalysisAdapter();assertThat(demo.supports(input(bakery))).isTrue();
        for(String field:List.of("businessName","industry","businessAgeMonths","requestedAmount","termMonths","loanPurpose","businessDescription")){
            ObjectNode changed=bakery.deepCopy(),app=(ObjectNode)changed.get("application");
            if(field.equals("businessAgeMonths"))app.put(field,19);
            else if(field.equals("requestedAmount"))app.put(field,new java.math.BigDecimal("600000.01"));
            else if(field.equals("termMonths"))app.put(field,13);
            else app.put(field,app.path(field).asText()+" другое");
            assertThat(demo.supports(input(changed))).as(field).isFalse();
        }
        for(String name:List.of("monthlyRevenue","operatingExpenses","existingObligationPayments","repaymentSource")){
            ObjectNode changed=bakery.deepCopy(),fact=(ObjectNode)changed.path("facts").path(name);
            if(name.equals("repaymentSource"))fact.put("value","Другой источник");else fact.put("value",fact.path("value").decimalValue().add(java.math.BigDecimal.ONE));
            assertThat(demo.supports(input(changed))).as(name).isFalse();
        }
        ObjectNode changed=bakery.deepCopy();((ObjectNode)changed.get("loanTerms")).put("productVersion","other-product");assertThat(demo.supports(input(changed))).isFalse();
    }
    static JsonNode named(String name)throws Exception {for(var f:fixtures())if(f.path("name").asText().equals(name))return f;throw new AssertionError(name);}
    @Test void workshopFixturesAreExactIsolatedAndConsistentWithTheirFacts()throws Exception {
        var unknown=named("task023-workshop-unknown-payment");var known=named("task023-workshop-known-payment-50000");var demo=new DemoAnalysisAdapter();
        assertThat(unknown.get("application")).isEqualTo(known.get("application"));assertThat(unknown.get("loanTerms")).isEqualTo(known.get("loanTerms"));
        assertThat(unknown.path("application").path("businessDescription").asText()).isEqualTo(DemoFactDialogueAdapter.WORKSHOP);
        assertThat(unknown.path("application").path("businessName").asText()).isEqualTo("Учебная мастерская");
        assertThat(unknown.path("application").path("loanPurpose").asText()).isEqualTo("Закупка запчастей и расходных материалов");
        // each exact input selects its own record; the verdicts differ and both pass the structural validator
        var u=demo.analyze(input(unknown));var k=demo.analyze(input(known));
        assertThat(u.report().verdict()).isEqualTo(AnalysisReport.Verdict.INSUFFICIENT_INFORMATION);assertThat(k.report().verdict()).isEqualTo(AnalysisReport.Verdict.RECOMMEND_FOR_REVIEW);
        assertThat(u.report().summary()).isNotEqualTo(k.report().summary());
        // consistency of the prepared texts with the facts (the validator only checks structure and references)
        var gap=u.report().missingInformation();assertThat(gap).hasSize(1);assertThat(gap.getFirst().inputRefs()).containsExactly("/confirmation/facts/existingObligationPayments");
        assertThat(gap.getFirst().text()).contains("платёж").contains("неизвестен");assertThat(u.report().rationale()).contains("неизвестен");
        assertThat(String.join(" ",u.report().summary(),u.report().rationale(),gap.getFirst().text())).doesNotContain("50000").doesNotContain("%");
        var all=String.join(" ",k.report().summary(),k.report().rationale(),k.report().riskFactors().getFirst().text());
        assertThat(all).contains("50000 RUB в месяц").doesNotContain("%").doesNotContain("одобр");assertThat(k.report().missingInformation()).isEmpty();assertThat(k.report().contradictions()).isEmpty();
        assertThat(k.report().riskFactors().getFirst().inputRefs()).containsExactly("/confirmation/facts/existingObligationPayments");
        // the payment value in the second record is the exact KNOWN 50000 MONTH fact, in no other form
        assertThat(known.path("facts").path("existingObligationPayments").path("value").decimalValue()).isEqualByComparingTo("50000");
        // near misses stay unsupported: other amounts, zero, NONE, other states, other application text or terms
        for(var change:List.<java.util.function.Consumer<ObjectNode>>of(
            f->((ObjectNode)f.path("facts").path("existingObligationPayments")).put("value",30000),
            f->((ObjectNode)f.path("facts").path("existingObligationPayments")).put("value",0),
            f->((ObjectNode)f.path("facts").path("existingObligationPayments")).put("value",new java.math.BigDecimal("50000.01")),
            f->((ObjectNode)f.path("facts").path("existingObligationPayments")).put("period","YEAR"),
            f->((ObjectNode)f.path("facts").path("existingObligationPayments")).put("state","NONE").putNull("value").putNull("period"),
            f->((ObjectNode)f.path("facts").path("monthlyRevenue")).put("value",900001),
            f->((ObjectNode)f.path("facts").path("repaymentSource")).put("value","бизнес"),
            f->((ObjectNode)f.path("application")).put("termMonths",13),
            f->((ObjectNode)f.path("application")).put("businessName","Учебная пекарня"),
            f->((ObjectNode)f.path("loanTerms")).put("annualRatePercent",19))) {
            ObjectNode a=known.deepCopy();change.accept(a);assertThat(demo.supports(input(a))).isFalse();
            ObjectNode b=unknown.deepCopy();change.accept(b);if(b.equals(unknown))continue;
            boolean sameAsKnown=b.path("facts").equals(known.path("facts"))&&b.path("application").equals(known.path("application"))&&b.path("loanTerms").equals(known.path("loanTerms"));
            if(!sameAsKnown)assertThat(demo.supports(input(b))).isFalse();
        }
        // zero is not UNKNOWN: a KNOWN 0 payment has no prepared workshop analysis
        ObjectNode zero=unknown.deepCopy();((ObjectNode)zero.path("facts").path("existingObligationPayments")).put("state","KNOWN").put("period","MONTH").put("value",0);
        assertThat(demo.supports(input(zero))).isFalse();
        // isolation from the bakery records: neither the bakery nor the older records match a workshop input and vice versa
        var bakery=named("task021-bakery-reviewed");assertThat(demo.supports(input(bakery))).isTrue();
        assertThat(demo.analyze(input(bakery)).report().verdict()).isEqualTo(AnalysisReport.Verdict.RECOMMEND_FOR_REVIEW);
        ObjectNode mixed=bakery.deepCopy();mixed.set("application",unknown.get("application").deepCopy());assertThat(demo.supports(input(mixed))).isFalse();
        ObjectNode mixed2=known.deepCopy();mixed2.set("facts",bakery.get("facts").deepCopy());assertThat(demo.supports(input(mixed2))).isFalse();
        // every record keeps a unique selector (application + canonical facts); eleven records after TASK-043
        var seen=new HashSet<String>();for(var f:fixtures())assertThat(seen.add(f.get("application").toString()+f.get("facts"))).isTrue();
        assertThat(fixtures().size()).isEqualTo(11);
    }
    @Test void everyUnknownConflictMustBeReferencedEvenWithStopFactor()throws Exception {
        var personal=fixtures().get(3);var input=input(personal);var facts=(ObjectNode)input.confirmation().facts();
        ((ObjectNode)facts.get("operatingExpenses")).put("state","UNKNOWN").putNull("value").putNull("period");
        ObjectNode wire=personal.get("wire").deepCopy();assertThatThrownBy(()->AnalysisResponseValidator.validate(wire.toString(),input,null)).isInstanceOf(ExtractionException.class);
        ((ObjectNode)wire.get("report")).putArray("missingInformation").addObject().put("text","Расходы неизвестны.").putArray("inputRefs").add("/confirmation/facts/operatingExpenses");
        assertThat(AnalysisResponseValidator.validate(wire.toString(),input,null).report().verdict()).isEqualTo(AnalysisReport.Verdict.NOT_RECOMMENDED);
        ((ObjectNode)facts.get("operatingExpenses")).put("state","CONFLICT");
        assertThatThrownBy(()->AnalysisResponseValidator.validate(wire.toString(),input,null)).isInstanceOf(ExtractionException.class);
        ((ObjectNode)wire.get("report")).putArray("contradictions").addObject().put("text","Противоречивые расходы.").putArray("inputRefs").add("/confirmation/facts/operatingExpenses");
        assertThat(AnalysisResponseValidator.validate(wire.toString(),input,null).report()).isNotNull();
    }
    @Test void stopBindingsCannotUseUnknownSourceOrOmitSavedCalculation()throws Exception {
        var fixture=fixtures().get(4);var input=input(fixture);var wire=(ObjectNode)fixture.get("wire").deepCopy();
        ((ObjectNode)input.confirmation().facts().get("repaymentSource")).put("state","UNKNOWN");
        assertThatThrownBy(()->AnalysisResponseValidator.validate(wire.toString(),input,null)).isInstanceOf(ExtractionException.class);
        var validInput=input(fixture);((ObjectNode)wire.path("report").path("stopFactors").get(0)).set("inputRefs",JSON.valueToTree(List.of("/application/requestedAmount","/confirmation/facts/monthlyRevenue","/confirmation/facts/repaymentSource")));
        assertThatThrownBy(()->AnalysisResponseValidator.validate(wire.toString(),validInput,null)).isInstanceOf(ExtractionException.class);
    }
}
