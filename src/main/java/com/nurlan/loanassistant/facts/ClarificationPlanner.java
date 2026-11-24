package com.nurlan.loanassistant.facts;

import com.nurlan.loanassistant.ai.BusinessFacts;
import com.nurlan.loanassistant.ai.BusinessFacts.State;
import java.util.Collection;
import java.util.List;

/**
 * Deterministic backend choice of the next clarification topic. Pure: it reads fact states and the
 * topics already asked, never changes a fact and never turns UNKNOWN into NONE.
 */
public final class ClarificationPlanner {
    public static final String LEGACY="LEGACY_UNCLASSIFIED";
    public static final int MAX_ROUNDS=5;
    /** Fixed priority order; the enum name is the persisted topic. */
    public enum Topic {
        MONTHLY_REVENUE("Укажите ежемесячную выручку бизнеса: сумму в рублях за один месяц. Пересчитывать годовую сумму в месячную не нужно: назовите именно месячную сумму, а если ее не знаете, так и ответьте."),
        OPERATING_EXPENSES("Укажите операционные расходы бизнеса: сумму в рублях и за какой период она указана (месяц или год)."),
        EXISTING_OBLIGATION_PAYMENTS("Есть ли у бизнеса действующие кредиты или другие регулярные платежи по обязательствам? Если есть, укажите сумму платежей в рублях и период (месяц или год). Если таких платежей точно нет, напишите, что их нет; если сумму вы не знаете, так и ответьте."),
        REPAYMENT_SOURCE("Из какого источника вы планируете погашать новый кредит?");
        private final String text;
        Topic(String text) {this.text=text;}
        public String text() {return text;}
    }
    /** topic==null means the dialogue is ready for the summary. */
    public record Plan(Topic topic) {
        public boolean summaryReady() {return topic==null;}
        public String text() {return topic==null?null:topic.text();}
    }
    private ClarificationPlanner() {}
    /** A terminal summary may retain UNKNOWN facts, but a conflict still needs explicit review. */
    public static boolean summarySufficient(BusinessFacts facts) {
        return facts.monthlyRevenue().state()!=State.CONFLICT
            && facts.operatingExpenses().state()!=State.CONFLICT
            && facts.existingObligationPayments().state()!=State.CONFLICT
            && facts.repaymentSource().state()!=State.CONFLICT;
    }
    public static Plan plan(BusinessFacts facts,Collection<String> askedTopics,int expectedRound) {
        if(expectedRound>=MAX_ROUNDS || askedTopics.contains(LEGACY) && expectedRound>0) return new Plan(null);
        for(Topic topic:List.of(Topic.values()))
            if(!askedTopics.contains(topic.name()) && unresolved(state(facts,topic))) return new Plan(topic);
        return new Plan(null);
    }
    private static State state(BusinessFacts f,Topic topic) {
        return switch(topic) {
            case MONTHLY_REVENUE -> f.monthlyRevenue().state();
            case OPERATING_EXPENSES -> f.operatingExpenses().state();
            case EXISTING_OBLIGATION_PAYMENTS -> f.existingObligationPayments().state();
            case REPAYMENT_SOURCE -> f.repaymentSource().state();
        };
    }
    private static boolean unresolved(State s) {return s==State.UNKNOWN || s==State.CONFLICT;}
}
