package com.nurlan.loanassistant.ai;

import org.junit.jupiter.api.Test;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import static org.assertj.core.api.Assertions.*;

class RevenueSmokeTest {
    @Test void refusesCallsWithoutBothIndependentGates() {
        var bytes = new ByteArrayOutputStream();
        var out = new PrintStream(bytes);
        assertThat(RevenueSmoke.run(new String[0], OpenAiMonthlyRevenueExtractor.TEST_KEY, out)).isEqualTo(2);
        assertThat(RevenueSmoke.run(new String[]{"--enable-paid-call"}, null, out)).isEqualTo(2);
        assertThat(RevenueSmoke.run(new String[]{"--enable-paid-call"}, " ", out)).isEqualTo(2);
        assertThat(bytes.toString()).doesNotContain(OpenAiMonthlyRevenueExtractor.TEST_KEY);
    }
}
