package com.nurlan.loanassistant.credit;

import java.math.BigDecimal;
import java.util.List;

public record RepaymentPlan(BigDecimal monthlyRate, BigDecimal regularPayment, BigDecimal lastPayment,
        BigDecimal totalInterest, BigDecimal totalRepayment, List<Period> schedule) {
    public RepaymentPlan { schedule = List.copyOf(schedule); }

    public record Period(int period, BigDecimal openingPrincipal, BigDecimal payment,
            BigDecimal interest, BigDecimal principalPart, BigDecimal closingPrincipal) {}
}
