package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.List;

/** Exact, documented fixtures only; never interprets arbitrary entrepreneur text. */
public final class DemoFactDialogueAdapter implements FactDialogueAdapter {
    public static final String COMPLETE="Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц. Источник: бизнес.";
    public static final String INCOMPLETE="Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц.";
    public static final String CONFLICT_SOURCE="Выручка 900000 рублей в месяц. DEMO: проверка конфликтующей выручки.";
    public static final String ANSWER="Источник: бизнес.";
    /** Third answer (asked: repayment source) answers it and also states a conflicting revenue. */
    public static final String THIRD_CONFLICT="Источник: бизнес. Выручка 700000 рублей в месяц.";
    /** Isolated TASK-023 scenario: an existing loan whose payment the entrepreneur does not know. */
    public static final String WORKSHOP="Мастерская ремонтирует бытовую технику. Ежемесячная выручка 900000 RUB, операционные расходы 600000 RUB в месяц. Есть действующий кредит. Источник погашения нового кредита — выручка мастерской.";
    public static final String WORKSHOP_QUESTION="Каков размер ежемесячного платежа по действующему кредиту? Если вы его не знаете, так и ответьте (DEMO).";
    private static final ObjectMapper JSON=new ObjectMapper();
    @Override public FactDialogueResult process(FactDialogueInput input) {
        var metadata=new ExtractionMetadata(null,"v1","v1",Duration.ZERO,0,null,null);
        String source=input.businessDescription();
        if(WORKSHOP.equals(source)) return workshop(input,metadata);
        boolean five=CONFLICT_SOURCE.equals(source), complete=COMPLETE.equals(source), incomplete=INCOMPLETE.equals(source);
        if(!five && !complete && !incomplete) throw unsupported(metadata);
        for(var round:input.history()) {
            String expected=five?(round.number()==3?THIRD_CONFLICT:"Не знаю."):ANSWER;
            if(!expected.equals(round.answer().strip()) || (!five && round.number()!=1)) throw unsupported(metadata);
        }
        ObjectNode root=JSON.createObjectNode().put("capacityExceeded",false);
        ObjectNode result=root.putObject("result"), facts=result.putObject("facts");
        boolean sufficient=!five && (complete || input.expectedRound()==1);
        result.put("sufficient",sufficient);
        // V11 compatibility can still reach the five-answer boundary before V12 topic planning.
        if(sufficient || input.expectedRound()==5) result.putNull("question");
        else result.putObject("question").put("text",five?"Уточните сведения о бизнесе (DEMO).":"Укажите источник погашения (DEMO).");
        var revenue=facts.putObject("monthlyRevenue");
        money(revenue,900000,"Выручка 900000 рублей в месяц.","SOURCE_TEXT",null);
        // The planner asks expenses, obligations and source; the third answer conflicts, so revenue is asked once as the fourth topic.
        if(five && input.expectedRound()>=3) {
            revenue.put("state","CONFLICT").putNull("value").putNull("period").put("conflictDescription","В исходном тексте и третьем ответе указана разная выручка.");
            candidate(revenue,700000,"Выручка 700000 рублей в месяц.","USER_ANSWER",3);
        }
        ObjectNode expenses=facts.putObject("operatingExpenses"), obligations=facts.putObject("existingObligationPayments"), repayment=facts.putObject("repaymentSource");
        if(five) {
            unknown(expenses,true);unknown(obligations,true);
            // Answers 1 and 2 («Не знаю.») respond to expenses and obligations and stay UNKNOWN; answer 3 responds to
            // the asked repayment source (KNOWN) and additionally states a conflicting revenue, asked once as topic 4.
            if(input.expectedRound()>=3) {
                repayment.put("state","KNOWN").put("value","бизнес").putNull("conflictDescription");
                repayment.putArray("candidates").addObject().put("origin","USER_ANSWER").put("round",3).put("quote",ANSWER).put("submittedValue","бизнес").putNull("period");
            } else unknown(repayment,false);
        }
        else {
            money(expenses,600000,"Расходы 600000 рублей в месяц.","SOURCE_TEXT",null);
            money(obligations,50000,"Платежи 50000 рублей в месяц.","SOURCE_TEXT",null);
            if(sufficient) {
                repayment.put("state","KNOWN").put("value","бизнес").putNull("conflictDescription");
                var c=repayment.putArray("candidates").addObject().put("origin",complete?"SOURCE_TEXT":"USER_ANSWER").put("quote",ANSWER).put("submittedValue","бизнес").putNull("period");
                if(complete)c.putNull("round");else c.put("round",1);
            } else unknown(repayment,false);
        }
        return check(root,input,metadata);
    }
    /**
     * The DEMO fixtures are written in the pre-V12 envelope (facts plus a question and sufficiency); they are validated as such,
     * unchanged. On V12 the server's planner ignores the question and sufficiency, and the facts-only contract revalidates the result.
     */
    private static FactDialogueResult check(ObjectNode root,FactDialogueInput input,ExtractionMetadata metadata) {
        var fixtureView=new FactDialogueInput(input.attemptId(),input.dataVersion(),input.businessDescription(),input.expectedRound(),input.history(),
            FactDialogueContract.QUESTION_AND_READINESS);
        return FactDialogueResponseValidator.validate(root.toString(),fixtureView,metadata);
    }
    /** Exact prepared workshop path: one question, then «Не знаю» ends the clarification with UNKNOWN. */
    private static FactDialogueResult workshop(FactDialogueInput input,ExtractionMetadata metadata) {
        for(var round:input.history()) {
            String answer=round.answer().strip();
            if(round.number()!=1 || !(answer.equals("Не знаю.") || answer.equals("Не знаю"))) throw unsupported(metadata);
        }
        boolean done=input.expectedRound()==1;
        ObjectNode root=JSON.createObjectNode().put("capacityExceeded",false);
        ObjectNode result=root.putObject("result"), facts=result.putObject("facts");
        result.put("sufficient",done);
        if(done) result.putNull("question"); else result.putObject("question").put("text",WORKSHOP_QUESTION);
        money(facts.putObject("monthlyRevenue"),900000,"Ежемесячная выручка 900000 RUB","SOURCE_TEXT",null);
        money(facts.putObject("operatingExpenses"),600000,"операционные расходы 600000 RUB в месяц","SOURCE_TEXT",null);
        ObjectNode obligations=facts.putObject("existingObligationPayments");
        unknown(obligations,true);
        // The source only says that a loan exists; no amount is claimed and UNKNOWN is never zero.
        obligations.withArray("candidates").addObject().put("origin","SOURCE_TEXT").putNull("round").put("quote","Есть действующий кредит").putNull("submittedValue").putNull("period");
        ObjectNode repayment=facts.putObject("repaymentSource");
        repayment.put("state","KNOWN").put("value","выручка мастерской").putNull("conflictDescription");
        repayment.putArray("candidates").addObject().put("origin","SOURCE_TEXT").putNull("round").put("quote","выручка мастерской").put("submittedValue","выручка мастерской").putNull("period");
        return check(root,input,metadata);
    }
    private static void unknown(ObjectNode n,boolean monetary) {n.put("state","UNKNOWN").putNull("value").putNull("conflictDescription");if(monetary)n.putNull("period");n.putArray("candidates");}
    private static void money(ObjectNode n,int amount,String quote,String origin,Integer round) {
        n.put("state","KNOWN").put("value",amount).put("period","MONTH").putNull("conflictDescription");n.putArray("candidates");candidate(n,amount,quote,origin,round);
    }
    private static void candidate(ObjectNode n,int amount,String quote,String origin,Integer round) {
        var c=n.withArray("candidates").addObject().put("origin",origin).put("quote",quote).put("submittedValue",amount).put("period","MONTH");
        if(round==null)c.putNull("round");else c.put("round",round);
    }
    private static ExtractionException unsupported(ExtractionMetadata m) {return new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,m,true);}
}
