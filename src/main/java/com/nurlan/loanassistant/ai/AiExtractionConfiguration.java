package com.nurlan.loanassistant.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiExtractionConfiguration {
    @Bean
    @ConditionalOnMissingBean(AnalysisAdapter.class)
    AnalysisAdapter analysisAdapter(@Value("${loan.ai.mode:DEMO}")String mode,
            @Value("${loan.ai.api-key:${OPENAI_API_KEY:}}")String key) {
        return "REAL".equals(mode)?new OpenAiAnalysisAdapter(key):new DemoAnalysisAdapter();
    }
    @Bean
    @ConditionalOnMissingBean(FactDialogueAdapter.class)
    FactDialogueAdapter factDialogueAdapter(@Value("${loan.ai.mode:DEMO}") String mode,
            @Value("${loan.ai.api-key:${OPENAI_API_KEY:}}") String key) {
        return "REAL".equals(mode)?new OpenAiFactDialogueAdapter(key):new DemoFactDialogueAdapter();
    }
    @Bean
    @ConditionalOnMissingBean(MonthlyRevenueExtractor.class)
    MonthlyRevenueExtractor monthlyRevenueExtractor(@Value("${loan.ai.api-key:${OPENAI_API_KEY:}}") String key) {
        return new OpenAiMonthlyRevenueExtractor(key);
    }
}
