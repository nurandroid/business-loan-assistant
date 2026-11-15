package com.nurlan.loanassistant.credit;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;

/** Exact monthly period calculation; no calendar assumptions and no credit verdict. */
public final class AnnuityCalculator {
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    public RepaymentPlan calculate(BigDecimal principal, int termMonths, LoanTerms terms) {
        if (!LoanProductPolicy.validAmount(principal) || termMonths < terms.minTermMonths()
                || termMonths > terms.maxTermMonths())
            throw new IllegalArgumentException("Principal or term outside product bounds");
        BigDecimal rate = terms.annualRatePercent().divide(new BigDecimal("100"), MC)
                .divide(new BigDecimal("12"), MC);
        BigDecimal unrounded;
        if (rate.signum() == 0) unrounded = principal.divide(BigDecimal.valueOf(termMonths), MC);
        else {
            BigDecimal q = BigDecimal.ONE.add(rate, MC).pow(termMonths, MC);
            unrounded = principal.multiply(rate, MC).multiply(q, MC)
                    .divide(q.subtract(BigDecimal.ONE, MC), MC);
        }
        BigDecimal regular = money(unrounded);
        BigDecimal opening = principal.setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal totalInterest = ZERO, totalRepayment = ZERO;
        var schedule = new ArrayList<RepaymentPlan.Period>(termMonths);
        for (int period = 1; period <= termMonths; period++) {
            BigDecimal interest = money(opening.multiply(rate, MC));
            BigDecimal principalPart = period == termMonths ? opening : regular.subtract(interest);
            BigDecimal payment = period == termMonths ? principalPart.add(interest) : regular;
            BigDecimal closing = opening.subtract(principalPart);
            if (principalPart.signum() < 0 || closing.signum() < 0)
                throw new IllegalArgumentException("Rate cannot produce a valid amortizing schedule");
            schedule.add(new RepaymentPlan.Period(period, opening, payment, interest, principalPart, closing));
            totalInterest = totalInterest.add(interest);
            totalRepayment = totalRepayment.add(payment);
            opening = closing;
        }
        return new RepaymentPlan(rate, regular, schedule.getLast().payment(), totalInterest,
                totalRepayment, schedule);
    }

    private static BigDecimal money(BigDecimal value) { return value.setScale(2, RoundingMode.HALF_UP); }
}
