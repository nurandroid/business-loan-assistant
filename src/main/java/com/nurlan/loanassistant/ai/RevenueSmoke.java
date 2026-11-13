package com.nurlan.loanassistant.ai;

import java.io.PrintStream;
import java.math.BigDecimal;

/** Separate manual entry point; never called by Spring or Maven verify. */
public final class RevenueSmoke {
    static final String SAMPLE = "Месячная выручка — 900000 рублей. Расходы — 600000 рублей";
    private RevenueSmoke() {}

    public static void main(String[] args) {
        if (args.length != 1 || !"--enable-paid-call".equals(args[0])) {
            System.err.println("No call made. Explicit --enable-paid-call is required.");
            System.exit(2);
        }
        System.exit(run(args, System.getenv("OPENAI_API_KEY"), System.out));
    }

    static int run(String[] args, String key, PrintStream output) {
        if (args.length != 1 || !"--enable-paid-call".equals(args[0]) || key == null || key.isBlank()) {
            output.println("No call made. Explicit opt-in and OPENAI_API_KEY are required.");
            return 2;
        }
        try {
            ExtractionResult result = new OpenAiMonthlyRevenueExtractor(key).extract(SAMPLE);
            if (result.monthlyRevenueRub() == null
                    || result.monthlyRevenueRub().compareTo(new BigDecimal("900000")) != 0) {
                output.println("Smoke failed: unexpected monthly revenue. " + result.metadata());
                return 1;
            }
            output.println("Smoke passed: monthlyRevenueRub=900000. " + result.metadata());
            return 0;
        } catch (ExtractionException failure) {
            output.println("Smoke failed: " + failure.kind() + ". " + failure.metadata());
            return 1;
        } catch (RuntimeException ignored) {
            output.println("Smoke failed: local configuration error.");
            return 1;
        }
    }
}
