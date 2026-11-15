package com.nurlan.loanassistant.credit;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AnnuityCalculatorTest {
    private final AnnuityCalculator calculator = new AnnuityCalculator();

    private LoanTerms terms(String rate) {
        return new LoanTerms("working-capital-demo-v1", "annuity-monthly-v1", "RUB", new BigDecimal(rate),
                "ANNUITY", "MONTHLY", LoanProductPolicy.MIN_AMOUNT, LoanProductPolicy.MAX_AMOUNT,
                LoanProductPolicy.MIN_TERM_MONTHS, LoanProductPolicy.MAX_TERM_MONTHS);
    }

    @Test void agreedExampleAndDeterministicRounding() {
        var principal = new BigDecimal("600000.00");
        var result = calculator.calculate(principal, 12, terms("18.00"));
        assertThat(result.monthlyRate()).isEqualByComparingTo("0.015");
        assertThat(result.regularPayment()).isEqualTo(new BigDecimal("55008.00"));
        assertThat(result.lastPayment()).isEqualTo(new BigDecimal("55007.96"));
        assertThat(result.totalInterest()).isEqualTo(new BigDecimal("60095.96"));
        assertThat(result.totalRepayment()).isEqualTo(new BigDecimal("660095.96"));
        assertThat(calculator.calculate(principal, 12, terms("18"))).isEqualTo(result);
        assertThat(principal).isEqualTo(new BigDecimal("600000.00"));
        assertBalances(principal, result);
    }

    @Test void allProductTermsAndBoundaryAmountsBalance() {
        for (String amount : new String[]{"300000.00", "300000.01", "4999999.99", "5000000.00"}) {
            for (int term = 6; term <= 36; term++) {
                var principal = new BigDecimal(amount);
                var result = calculator.calculate(principal, term, terms("18"));
                assertThat(result.schedule()).hasSize(term);
                assertBalances(principal, result);
            }
        }
    }

    @Test void zeroRateAdjustsFinalPaymentAndDoesNotRoundInput() {
        var principal = new BigDecimal("300000.01");
        var result = calculator.calculate(principal, 6, terms("0"));
        assertThat(result.regularPayment()).isEqualByComparingTo("50000.00");
        assertThat(result.lastPayment()).isEqualByComparingTo("50000.01");
        assertThat(result.totalInterest()).isEqualByComparingTo("0");
        assertBalances(principal, result);
        assertThatThrownBy(() -> calculator.calculate(new BigDecimal("300000.001"), 6, terms("18")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void rejectsOutsideContractAndNegativeRate() {
        for (String amount : new String[]{"299999.99", "5000000.01", "-1"})
            assertThatThrownBy(() -> calculator.calculate(new BigDecimal(amount), 12, terms("18")))
                    .isInstanceOf(IllegalArgumentException.class);
        for (int term : new int[]{0, 5, 37})
            assertThatThrownBy(() -> calculator.calculate(new BigDecimal("600000"), term, terms("18")))
                    .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> terms("-0.01")).isInstanceOf(IllegalArgumentException.class);
    }

    private void assertBalances(BigDecimal principal, RepaymentPlan plan) {
        BigDecimal principalSum = BigDecimal.ZERO, interestSum = BigDecimal.ZERO, paymentSum = BigDecimal.ZERO;
        BigDecimal previous = principal;
        int period = 0;
        for (var row : plan.schedule()) {
            assertThat(row.period()).isEqualTo(++period);
            assertThat(row.openingPrincipal()).isEqualByComparingTo(previous);
            assertThat(row.payment()).isEqualByComparingTo(row.principalPart().add(row.interest()));
            assertThat(row.closingPrincipal()).isEqualByComparingTo(row.openingPrincipal().subtract(row.principalPart()));
            assertThat(row.principalPart().signum()).isGreaterThanOrEqualTo(0);
            assertThat(row.interest().scale()).isEqualTo(2);
            principalSum = principalSum.add(row.principalPart());
            interestSum = interestSum.add(row.interest());
            paymentSum = paymentSum.add(row.payment());
            previous = row.closingPrincipal();
        }
        assertThat(principalSum).isEqualByComparingTo(principal);
        assertThat(interestSum).isEqualByComparingTo(plan.totalInterest());
        assertThat(paymentSum).isEqualByComparingTo(plan.totalRepayment());
        assertThat(paymentSum).isEqualByComparingTo(principal.add(interestSum));
        assertThat(previous).isEqualTo(new BigDecimal("0.00"));
    }
}
