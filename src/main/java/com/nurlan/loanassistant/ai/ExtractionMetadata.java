package com.nurlan.loanassistant.ai;

import java.time.Duration;

/** Null token counts mean unavailable usage, never zero consumption. */
public record ExtractionMetadata(String model, String instructionVersion, String schemaVersion,
                                 Duration duration, int sends, Long inputTokens, Long outputTokens) {}
