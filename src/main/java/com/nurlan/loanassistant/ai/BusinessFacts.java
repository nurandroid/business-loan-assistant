package com.nurlan.loanassistant.ai;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Contract-shaped immutable values. All provider values are validated before construction. */
public record BusinessFacts(MonetaryFact monthlyRevenue, MonetaryFact operatingExpenses,
                            MonetaryFact existingObligationPayments, TextFact repaymentSource) {
    public enum State { UNKNOWN, KNOWN, NONE, CONFLICT }
    public enum Period { MONTH, YEAR }
    public enum Origin { SOURCE_TEXT, USER_ANSWER, USER_EDIT }
    public record MonetaryFact(State state, BigDecimal value, Period period,
                               List<Candidate> candidates, String conflictDescription) {
        public MonetaryFact { candidates = List.copyOf(candidates); }
    }
    public record TextFact(State state, String value, List<Candidate> candidates, String conflictDescription) {
        public TextFact { candidates = List.copyOf(candidates); }
    }
    /** submittedValue is exactly BigDecimal, String or null, as in TASK-010's union. */
    public record Candidate(Origin origin, int dataVersion, UUID attemptId, Integer round,
                            String quote, @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using=FactSubmittedValueDeserializer.class) Object submittedValue, Period period) {
        public Candidate {
            if (submittedValue != null && !(submittedValue instanceof BigDecimal) && !(submittedValue instanceof String))
                throw new IllegalArgumentException("Invalid candidate value type");
        }
    }
}
