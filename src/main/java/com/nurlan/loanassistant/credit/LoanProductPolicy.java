package com.nurlan.loanassistant.credit;

import java.math.BigDecimal;

/** Current contract bounds; extending them also requires coordinated API and DB changes. */
public final class LoanProductPolicy {
    public static final BigDecimal MIN_AMOUNT = new BigDecimal("300000");
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("5000000");
    public static final int MIN_TERM_MONTHS = 6;
    public static final int MAX_TERM_MONTHS = 36;

    private LoanProductPolicy() {}

    public static boolean validAmount(BigDecimal amount) {
        return amount != null && amount.compareTo(MIN_AMOUNT) >= 0
                && amount.compareTo(MAX_AMOUNT) <= 0 && amount.stripTrailingZeros().scale() <= 2;
    }
}
