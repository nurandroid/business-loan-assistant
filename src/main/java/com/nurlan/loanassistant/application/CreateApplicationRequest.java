package com.nurlan.loanassistant.application;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.math.BigDecimal;

@JsonDeserialize(using = CreateApplicationRequestDeserializer.class)
public record CreateApplicationRequest(
        String businessName, String industry, Integer businessAgeMonths,
        BigDecimal requestedAmount, Integer termMonths,
        String loanPurpose, String businessDescription) {}
