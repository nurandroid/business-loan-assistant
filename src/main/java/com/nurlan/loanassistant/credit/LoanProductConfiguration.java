package com.nurlan.loanassistant.credit;

import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class LoanProductConfiguration {
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean(name="loanProductRegistration")
    @org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization
    org.springframework.beans.factory.SmartInitializingSingleton loanProductRegistration(LoanProductRegistry registry, LoanTerms terms) {
        return () -> registry.register(terms);
    }
    @Bean
    LoanTerms loanTerms(@Value("${loan.product.version:working-capital-demo-v1}") String version,
            @Value("${loan.product.annual-rate-percent:18.00}") BigDecimal rate,
            @Value("${loan.product.calculation-version:annuity-monthly-v1}") String calculation,
            @Value("${loan.product.currency:RUB}") String currency,
            @Value("${loan.product.repayment-type:ANNUITY}") String type,
            @Value("${loan.product.payment-frequency:MONTHLY}") String frequency) {
        return new LoanTerms(version, calculation, currency, rate, type, frequency,
                LoanProductPolicy.MIN_AMOUNT, LoanProductPolicy.MAX_AMOUNT,
                LoanProductPolicy.MIN_TERM_MONTHS, LoanProductPolicy.MAX_TERM_MONTHS);
    }

    @Bean
    AnnuityCalculator annuityCalculator() { return new AnnuityCalculator(); }
}
