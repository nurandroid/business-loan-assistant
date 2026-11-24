package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** TASK-023: the workshop dialogue is an isolated exact branch; the older prepared scenarios keep their behavior. */
class DemoFactDialogueWorkshopTest {
    static final ObjectMapper JSON=new ObjectMapper();
    final DemoFactDialogueAdapter adapter=new DemoFactDialogueAdapter();
    final UUID attempt=UUID.randomUUID();
    FactDialogueInput input(String description,int rounds,String... answers) {
        var history=new ArrayList<FactDialogueInput.Round>();
        for(int i=0;i<rounds;i++) history.add(new FactDialogueInput.Round(i+1,"Вопрос "+(i+1),answers[i]));
        return new FactDialogueInput(attempt,1,description,rounds,history);
    }
    JsonNode facts(FactDialogueResult r) {return JSON.valueToTree(r.result()).path("facts");}
    void unsupported(FactDialogueInput in) {
        assertThatThrownBy(()->adapter.process(in)).isInstanceOfSatisfying(ExtractionException.class,e->assertThat(e.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE));
    }

    @Test void workshopAsksAboutThePaymentAndKeepsItUnknownWithoutZero() {
        var in=input(DemoFactDialogueAdapter.WORKSHOP,0);var first=adapter.process(in).validated(in);
        assertThat(first.result().sufficient()).isFalse();assertThat(first.result().question().text()).contains("платежа по действующему кредиту");
        var f=facts(first);
        assertThat(f.path("monthlyRevenue").path("value").decimalValue()).isEqualByComparingTo("900000");assertThat(f.path("monthlyRevenue").path("period").asText()).isEqualTo("MONTH");
        assertThat(f.path("operatingExpenses").path("value").decimalValue()).isEqualByComparingTo("600000");assertThat(f.path("operatingExpenses").path("period").asText()).isEqualTo("MONTH");
        var obligations=f.path("existingObligationPayments");
        assertThat(obligations.path("state").asText()).isEqualTo("UNKNOWN");assertThat(obligations.path("value").isNull()).isTrue();assertThat(obligations.path("period").isNull()).isTrue();
        assertThat(obligations.path("candidates")).hasSize(1);assertThat(obligations.path("candidates").get(0).path("submittedValue").isNull()).isTrue();
        assertThat(f.path("repaymentSource").path("state").asText()).isEqualTo("KNOWN");assertThat(f.path("repaymentSource").path("value").asText()).isEqualTo("выручка мастерской");
        for(String answer:List.of("Не знаю.","Не знаю","  Не знаю.  ")) {
            var second=input(DemoFactDialogueAdapter.WORKSHOP,1,answer);var done=adapter.process(second).validated(second);
            assertThat(done.result().sufficient()).isTrue();assertThat(done.result().question()).isNull();
            assertThat(facts(done)).isEqualTo(f);
            assertThat(facts(done).path("existingObligationPayments").path("state").asText()).isEqualTo("UNKNOWN");
        }
    }

    @Test void workshopRejectsOtherRepliesAndLongerHistoryWithoutChangingTheDemoGlobally() {
        unsupported(input(DemoFactDialogueAdapter.WORKSHOP,1,"Платёж 50000 рублей"));
        unsupported(input(DemoFactDialogueAdapter.WORKSHOP,1,DemoFactDialogueAdapter.ANSWER));
        unsupported(input(DemoFactDialogueAdapter.WORKSHOP,1,"не знаю."));
        unsupported(input(DemoFactDialogueAdapter.WORKSHOP,2,"Не знаю.","Не знаю."));
        unsupported(input(DemoFactDialogueAdapter.WORKSHOP+" ",0));
        unsupported(input(DemoFactDialogueAdapter.WORKSHOP.replace("900000","900001"),0));
    }

    @Test void olderScenariosKeepTheirExactRulesAndOutput() {
        // «Не знаю» and «Не знаю.» remain unsupported for the bakery dialogue; only the exact old answer works.
        for(String bad:List.of("Не знаю.","Не знаю","бизнес")) unsupported(input(DemoFactDialogueAdapter.INCOMPLETE,1,bad));
        var question=input(DemoFactDialogueAdapter.INCOMPLETE,0);var q=adapter.process(question);
        assertThat(q.result().sufficient()).isFalse();assertThat(q.result().question().text()).isEqualTo("Укажите источник погашения (DEMO).");
        assertThat(facts(q).path("existingObligationPayments").path("value").decimalValue()).isEqualByComparingTo("50000");
        var answered=input(DemoFactDialogueAdapter.INCOMPLETE,1,DemoFactDialogueAdapter.ANSWER);var a=adapter.process(answered);
        assertThat(a.result().sufficient()).isTrue();assertThat(facts(a).path("repaymentSource").path("value").asText()).isEqualTo("бизнес");
        var complete=adapter.process(input(DemoFactDialogueAdapter.COMPLETE,0));assertThat(complete.result().sufficient()).isTrue();
        assertThat(facts(complete).path("existingObligationPayments").path("state").asText()).isEqualTo("KNOWN");
        // CONFLICT_SOURCE: «Не знаю.» twice, then the revenue-correcting third answer; workshop rules do not leak into it.
        var third=input(DemoFactDialogueAdapter.CONFLICT_SOURCE,2,"Не знаю.","Не знаю.");assertThat(adapter.process(third).result().sufficient()).isFalse();
        unsupported(input(DemoFactDialogueAdapter.CONFLICT_SOURCE,1,"Не знаю"));
        var fourth=input(DemoFactDialogueAdapter.CONFLICT_SOURCE,4,"Не знаю.","Не знаю.",DemoFactDialogueAdapter.THIRD_CONFLICT,"Не знаю.");
        var last=adapter.process(fourth);assertThat(last.result().sufficient()).isFalse();assertThat(facts(last).path("monthlyRevenue").path("state").asText()).isEqualTo("CONFLICT");
        assertThat(facts(last).path("repaymentSource").path("state").asText()).isEqualTo("KNOWN");assertThat(facts(last).path("repaymentSource").path("value").asText()).isEqualTo("бизнес");
        assertThat(facts(adapter.process(third)).path("repaymentSource").path("state").asText()).isEqualTo("UNKNOWN");
        // the workshop description with the bakery answer, and the bakery description with the workshop question flow, do not mix
        unsupported(input("Другое описание",0));
    }

    @Test void adapterHoldsNoStateBetweenRuns() {
        var in=input(DemoFactDialogueAdapter.WORKSHOP,0);
        JsonNode first=JSON.valueToTree(adapter.process(in).result());
        for(int i=0;i<3;i++) {JsonNode again=JSON.valueToTree(new DemoFactDialogueAdapter().process(in).result());assertThat(again).isEqualTo(first);}
        JsonNode same=JSON.valueToTree(adapter.process(in).result());assertThat(same).isEqualTo(first);
    }
}
