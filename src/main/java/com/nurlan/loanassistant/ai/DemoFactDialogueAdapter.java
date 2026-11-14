package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.List;

/** Exact, documented fixtures only; never interprets arbitrary entrepreneur text. */
public final class DemoFactDialogueAdapter implements FactDialogueAdapter {
    public static final String COMPLETE="Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц. Источник: бизнес.";
    public static final String INCOMPLETE="Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц.";
    public static final String FIVE="Выручка 900000 рублей в месяц. DEMO: пять уточнений.";
    public static final String ANSWER="Источник: бизнес.";
    public static final String FIFTH="Выручка 700000 рублей в месяц.";
    private static final ObjectMapper JSON=new ObjectMapper();
    @Override public FactDialogueResult process(FactDialogueInput input) {
        var metadata=new ExtractionMetadata(null,"v1","v1",Duration.ZERO,0,null,null);
        String source=input.businessDescription();
        boolean five=FIVE.equals(source), complete=COMPLETE.equals(source), incomplete=INCOMPLETE.equals(source);
        if(!five && !complete && !incomplete) throw unsupported(metadata);
        for(var round:input.history()) {
            String expected=five?(round.number()==5?FIFTH:"Не знаю."):ANSWER;
            if(!expected.equals(round.answer().strip()) || (!five && round.number()!=1)) throw unsupported(metadata);
        }
        ObjectNode root=JSON.createObjectNode().put("capacityExceeded",false);
        ObjectNode result=root.putObject("result"), facts=result.putObject("facts");
        boolean sufficient=!five && (complete || input.expectedRound()==1);
        result.put("sufficient",sufficient);
        if(sufficient || input.expectedRound()==5) result.putNull("question");
        else result.putObject("question").put("text",five?"Уточните сведения о бизнесе (DEMO).":"Укажите источник погашения (DEMO).");
        var revenue=facts.putObject("monthlyRevenue");
        money(revenue,900000,"Выручка 900000 рублей в месяц.","SOURCE_TEXT",null);
        if(five && input.expectedRound()==5) {
            revenue.put("state","CONFLICT").putNull("value").putNull("period").put("conflictDescription","В исходном тексте и пятом ответе указана разная выручка.");
            candidate(revenue,700000,FIFTH,"USER_ANSWER",5);
        }
        ObjectNode expenses=facts.putObject("operatingExpenses"), obligations=facts.putObject("existingObligationPayments"), repayment=facts.putObject("repaymentSource");
        if(five) {unknown(expenses,true);unknown(obligations,true);unknown(repayment,false);}
        else {
            money(expenses,600000,"Расходы 600000 рублей в месяц.","SOURCE_TEXT",null);
            money(obligations,50000,"Платежи 50000 рублей в месяц.","SOURCE_TEXT",null);
            if(sufficient) {
                repayment.put("state","KNOWN").put("value","бизнес").putNull("conflictDescription");
                var c=repayment.putArray("candidates").addObject().put("origin",complete?"SOURCE_TEXT":"USER_ANSWER").put("quote",ANSWER).put("submittedValue","бизнес").putNull("period");
                if(complete)c.putNull("round");else c.put("round",1);
            } else unknown(repayment,false);
        }
        return FactDialogueResponseValidator.validate(root.toString(),input,metadata);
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
