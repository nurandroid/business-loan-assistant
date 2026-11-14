package com.nurlan.loanassistant.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiExtractionConfiguration {
    @Bean
    @ConditionalOnMissingBean(MonthlyRevenueExtractor.class)
    MonthlyRevenueExtractor monthlyRevenueExtractor(@Value("${loan.ai.api-key:${OPENAI_API_KEY:}}") String key) {
        return new OpenAiMonthlyRevenueExtractor(key);
    }
}
