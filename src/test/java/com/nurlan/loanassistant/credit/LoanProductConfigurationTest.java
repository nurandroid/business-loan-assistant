package com.nurlan.loanassistant.credit;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.*;

class LoanProductConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(LoanProductConfiguration.class)
            .withBean(LoanProductRegistry.class, () -> org.mockito.Mockito.mock(LoanProductRegistry.class));

    @Test void defaultAndConfiguredTermsAndReadOnlyController() {
        runner.run(ctx -> {
            var terms = ctx.getBean(LoanTerms.class);
            assertThat(terms.productVersion()).isEqualTo("working-capital-demo-v1");
            assertThat(terms.annualRatePercent()).isEqualByComparingTo("18.00");
            assertThat(new LoanProductController(terms).get()).isSameAs(terms);
        });
        runner.withPropertyValues("loan.product.version=working-capital-demo-v2", "loan.product.annual-rate-percent=12.50")
                .run(ctx -> {
                    assertThat(ctx.getBean(LoanTerms.class).annualRatePercent()).isEqualByComparingTo("12.50");
                    assertThat(ctx.getBean(LoanTerms.class).productVersion()).endsWith("v2");
                });
    }

    @Test void unsupportedOrMalformedConfigurationFailsStartup() {
        for (String setting : new String[]{"currency=USD", "repayment-type=DIFFERENTIATED",
                "payment-frequency=YEARLY", "calculation-version=v2", "annual-rate-percent=-1",
                "annual-rate-percent=NaN", "version=in valid", "version="}) {
            runner.withPropertyValues("loan.product." + setting).run(ctx -> assertThat(ctx).hasFailed());
        }
        assertThatThrownBy(() -> new LoanTerms("v1", "annuity-monthly-v1", "RUB", BigDecimal.TEN,
                "ANNUITY", "MONTHLY", BigDecimal.ONE, LoanProductPolicy.MAX_AMOUNT, 6, 36))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoanTerms(" invalid", "annuity-monthly-v1", "RUB", BigDecimal.TEN,
                "ANNUITY", "MONTHLY", LoanProductPolicy.MIN_AMOUNT, LoanProductPolicy.MAX_AMOUNT, 6, 36))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
