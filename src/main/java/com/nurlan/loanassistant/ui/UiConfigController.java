package com.nurlan.loanassistant.ui;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Only the same server-selected mode used by the AI services is public. */
@RestController
public class UiConfigController {
    private final Config config;
    public UiConfigController(@Value("${loan.ai.mode:DEMO}") String mode) {
        if (!java.util.Set.of("DEMO", "REAL").contains(mode)) throw new IllegalArgumentException("Invalid AI mode");
        config = new Config(mode);
    }
    public record Config(String aiMode) {}
    @GetMapping(value = "/api/ui/config", produces = "application/json")
    public Config get() { return config; }
}
