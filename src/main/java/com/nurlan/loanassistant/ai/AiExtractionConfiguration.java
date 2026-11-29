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
            @Value("${loan.ai.api-key:${OPENAI_API_KEY:}}") String key,
            @Value("${loan.ai.evaluation-output.enabled:false}") boolean captureEnabled,
            @Value("${loan.ai.evaluation-output.directory:}") String captureDirectory) {
        boolean real = "REAL".equals(mode);
        // Evaluation-only capture: explicit opt-in, REAL mode only; otherwise startup fails rather than silently ignoring it.
        // Use only in the isolated fictional-data evaluation, with an access-restricted host directory or a dedicated
        // evaluation mount outside Git: the application checks location and writability, not access restrictions.
        if (captureEnabled && !real) throw new IllegalStateException("Evaluation output capture requires REAL mode");
        if (!real) return new DemoFactDialogueAdapter();
        var capture = captureEnabled
                ? DialogueOutputCapture.enabled(captureDirectory.isBlank() ? null : java.nio.file.Path.of(captureDirectory))
                : DialogueOutputCapture.disabled();
        return new OpenAiFactDialogueAdapter(key, capture);
    }
    @Bean
    @ConditionalOnMissingBean(MonthlyRevenueExtractor.class)
    MonthlyRevenueExtractor monthlyRevenueExtractor(@Value("${loan.ai.api-key:${OPENAI_API_KEY:}}") String key) {
        return new OpenAiMonthlyRevenueExtractor(key);
    }
}
