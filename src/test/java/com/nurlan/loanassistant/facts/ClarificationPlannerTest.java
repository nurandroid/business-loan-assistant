package com.nurlan.loanassistant.facts;

import static org.assertj.core.api.Assertions.assertThat;

import com.nurlan.loanassistant.ai.BusinessFacts;
import com.nurlan.loanassistant.ai.BusinessFacts.*;
import com.nurlan.loanassistant.facts.ClarificationPlanner.Topic;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClarificationPlannerTest {
    private static MonetaryFact money(State s) {
        return new MonetaryFact(s,s==State.KNOWN?new BigDecimal("1"):null,s==State.KNOWN?Period.MONTH:null,List.of(),s==State.CONFLICT?"x":null);
    }
    private static BusinessFacts facts(State revenue,State expenses,State obligations,State source) {
        return new BusinessFacts(money(revenue),money(expenses),money(obligations),
            new TextFact(source,source==State.KNOWN?"s":null,List.of(),source==State.CONFLICT?"x":null));
    }
    private static final BusinessFacts ALL_UNKNOWN=facts(State.UNKNOWN,State.UNKNOWN,State.UNKNOWN,State.UNKNOWN);

    @Test void fixedPriorityAndEachTopicAtMostOnce() {
        Set<String> asked=new java.util.LinkedHashSet<>();
        var order=new java.util.ArrayList<Topic>();
        for(int round=0;round<4;round++) {
            var plan=ClarificationPlanner.plan(ALL_UNKNOWN,asked,round);
            assertThat(plan.summaryReady()).isFalse();
            order.add(plan.topic());asked.add(plan.topic().name());
        }
        assertThat(order).containsExactly(Topic.MONTHLY_REVENUE,Topic.OPERATING_EXPENSES,Topic.EXISTING_OBLIGATION_PAYMENTS,Topic.REPAYMENT_SOURCE);
        // Still UNKNOWN but every topic is exhausted: summary, no repeated question.
        var done=ClarificationPlanner.plan(ALL_UNKNOWN,asked,4);
        assertThat(done.summaryReady()).isTrue();assertThat(done.text()).isNull();
    }
    @Test void onlyUnknownAndConflictAreEligible() {
        assertThat(ClarificationPlanner.plan(facts(State.KNOWN,State.NONE,State.NONE,State.KNOWN),Set.of(),0).summaryReady()).isTrue();
        assertThat(ClarificationPlanner.plan(facts(State.KNOWN,State.KNOWN,State.NONE,State.UNKNOWN),Set.of(),0).topic()).isEqualTo(Topic.REPAYMENT_SOURCE);
        assertThat(ClarificationPlanner.plan(facts(State.KNOWN,State.CONFLICT,State.UNKNOWN,State.KNOWN),Set.of(),0).topic()).isEqualTo(Topic.OPERATING_EXPENSES);
        // An asked CONFLICT is not asked again; the next eligible topic follows.
        assertThat(ClarificationPlanner.plan(facts(State.KNOWN,State.CONFLICT,State.UNKNOWN,State.KNOWN),Set.of("OPERATING_EXPENSES"),1).topic())
            .isEqualTo(Topic.EXISTING_OBLIGATION_PAYMENTS);
    }
    @Test void legacyUnclassifiedQuestionPublishesSummaryAfterItsAnswer() {
        var plan=ClarificationPlanner.plan(ALL_UNKNOWN,Set.of(ClarificationPlanner.LEGACY),1);
        assertThat(plan.summaryReady()).isTrue();
        // Mixed with canonical rows, the legacy marker still stops the attempt.
        assertThat(ClarificationPlanner.plan(ALL_UNKNOWN,Set.of(ClarificationPlanner.LEGACY,"MONTHLY_REVENUE"),2).summaryReady()).isTrue();
    }
    @Test void maxRoundIsAHardCap() {
        assertThat(ClarificationPlanner.plan(ALL_UNKNOWN,Set.of(),5).summaryReady()).isTrue();
        assertThat(ClarificationPlanner.plan(ALL_UNKNOWN,Set.of(),6).summaryReady()).isTrue();
    }
    @Test void planningNeverChangesFactsOrPromotesUnknownToNone() {
        var facts=facts(State.UNKNOWN,State.KNOWN,State.UNKNOWN,State.CONFLICT);
        var before=facts.toString();
        Set<String> asked=Set.of("MONTHLY_REVENUE","EXISTING_OBLIGATION_PAYMENTS","REPAYMENT_SOURCE");
        var plan=ClarificationPlanner.plan(facts,asked,3);
        assertThat(plan.summaryReady()).isTrue();
        assertThat(facts.toString()).isEqualTo(before);
        assertThat(facts.existingObligationPayments().state()).isEqualTo(State.UNKNOWN);
    }
    @Test void terminalSufficiencyAllowsUnknownButNotConflict() {
        assertThat(ClarificationPlanner.summarySufficient(facts(State.UNKNOWN,State.NONE,State.KNOWN,State.KNOWN))).isTrue();
        assertThat(ClarificationPlanner.summarySufficient(facts(State.CONFLICT,State.NONE,State.KNOWN,State.KNOWN))).isFalse();
        assertThat(ClarificationPlanner.summarySufficient(facts(State.KNOWN,State.KNOWN,State.NONE,State.CONFLICT))).isFalse();
    }
    @Test void monthlyRevenuePromptRequestsMonthlyRubAmount() {
        assertThat(Topic.MONTHLY_REVENUE.text()).contains("за один месяц").doesNotContain("месяц или год");
        for(Topic t:Topic.values()) assertThat(t.text()).isNotBlank();
    }
}
