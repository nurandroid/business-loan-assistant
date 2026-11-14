package com.nurlan.loanassistant.ai;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Duration;
import static org.assertj.core.api.Assertions.*;

class RevenueResponseValidatorTest {
    private static final ExtractionMetadata META = new ExtractionMetadata(
            "gpt-5.4-mini-2026-03-17", "v1", "v1", Duration.ZERO, 1, null, null);

    @Test
    void preservesExactDecimalAndZeroAndUnknown() {
        String source = "Monthly revenue RUB 9007199254740993.01; zero 0";
        var result = RevenueResponseValidator.validate(
                "{\"monthlyRevenueRub\":9007199254740993.01,\"evidence\":\"9007199254740993.01\"}", source, META);
        assertThat(result.monthlyRevenueRub()).isEqualByComparingTo(new BigDecimal("9007199254740993.01"));
        assertThat(RevenueResponseValidator.validate(
                "{\"monthlyRevenueRub\":0,\"evidence\":\"zero 0\"}", source, META).monthlyRevenueRub()).isZero();
        assertThat(RevenueResponseValidator.validate(
                "{\"monthlyRevenueRub\":null,\"evidence\":null}", source, META).monthlyRevenueRub()).isNull();
        assertThat(result.metadata().inputTokens()).isNull();
    }

    @Test
    void rejectsInvalidStructurePrecisionEvidenceAndNullPairs() {
        for (String json : new String[] {
                "{}", "[]", "null", "{\"monthlyRevenueRub\":0}",
                "{\"monthlyRevenueRub\":0,\"evidence\":\"0\",\"extra\":0}",
                "{\"monthlyRevenueRub\":\"0\",\"evidence\":\"0\"}",
                "{\"monthlyRevenueRub\":true,\"evidence\":\"0\"}",
                "{\"monthlyRevenueRub\":-1,\"evidence\":\"0\"}",
                "{\"monthlyRevenueRub\":0.001,\"evidence\":\"0\"}",
                "{\"monthlyRevenueRub\":null,\"evidence\":\"0\"}",
                "{\"monthlyRevenueRub\":0,\"evidence\":null}",
                "{\"monthlyRevenueRub\":0,\"evidence\":5}",
                "{\"monthlyRevenueRub\":0,\"evidence\":\"\"}",
                "{\"monthlyRevenueRub\":0,\"evidence\":\" \"}",
                "{\"monthlyRevenueRub\":0,\"evidence\":\"invented\"}",
                "{\"monthlyRevenueRub\":0,\"monthlyRevenueRub\":1,\"evidence\":\"0\"}",
                "{\"monthlyRevenueRub\":0,\"evidence\":\"0\"} {}"
        }) {
            assertThatThrownBy(() -> RevenueResponseValidator.validate(json, "0", META))
                    .isInstanceOfSatisfying(ExtractionException.class,
                            e -> assertThat(e.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE));
        }
        assertThat(RevenueResponseValidator.validate(
                "{\"monthlyRevenueRub\":1.23000,\"evidence\":\"0\"}", "0", META).monthlyRevenueRub())
                .isEqualByComparingTo("1.23");
    }

    @Test
    void checksUtf16InputWithoutTrimmingOrIncludingSourceInError() {
        for (String source : new String[] {null, "", " \n", "a".repeat(10001), "😀".repeat(5001)}) {
            assertThatThrownBy(() -> MonthlyRevenueExtractor.validateSource(source))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        MonthlyRevenueExtractor.validateSource("😀".repeat(5000));
    }
}
