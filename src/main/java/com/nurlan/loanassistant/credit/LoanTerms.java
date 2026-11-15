package com.nurlan.loanassistant.credit;

import java.math.BigDecimal;
import java.util.Objects;

/** Value snapshot. A persisted productVersion must never be rebound to different terms. */
public record LoanTerms(String productVersion, String calculationVersion, String currency,
        BigDecimal annualRatePercent, String repaymentType, String paymentFrequency,
        BigDecimal minAmount, BigDecimal maxAmount, int minTermMonths, int maxTermMonths) {
    public LoanTerms {
        if (productVersion == null || !productVersion.matches("[A-Za-z0-9._-]{1,64}"))
            throw new IllegalArgumentException("Invalid productVersion");
        if (!"annuity-monthly-v1".equals(calculationVersion) || !"RUB".equals(currency)
                || !"ANNUITY".equals(repaymentType) || !"MONTHLY".equals(paymentFrequency))
            throw new IllegalArgumentException("Unsupported product calculation, currency, type or frequency");
        Objects.requireNonNull(annualRatePercent, "annualRatePercent");
        if (annualRatePercent.signum() < 0)
            throw new IllegalArgumentException("annualRatePercent must be nonnegative");
        annualRatePercent = annualRatePercent.stripTrailingZeros();
        if (minAmount == null || maxAmount == null
                || minAmount.compareTo(LoanProductPolicy.MIN_AMOUNT) != 0
                || maxAmount.compareTo(LoanProductPolicy.MAX_AMOUNT) != 0
                || minTermMonths != LoanProductPolicy.MIN_TERM_MONTHS
                || maxTermMonths != LoanProductPolicy.MAX_TERM_MONTHS)
            throw new IllegalArgumentException("Product bounds must match the current API and database contract");
        minAmount = LoanProductPolicy.MIN_AMOUNT;
        maxAmount = LoanProductPolicy.MAX_AMOUNT;
    }
}
