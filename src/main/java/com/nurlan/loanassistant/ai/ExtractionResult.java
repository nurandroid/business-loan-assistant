package com.nurlan.loanassistant.ai;

import java.math.BigDecimal;

public record ExtractionResult(BigDecimal monthlyRevenueRub, String evidence, ExtractionMetadata metadata) {}
