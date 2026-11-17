package com.nurlan.loanassistant.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.nurlan.loanassistant.ai.ProviderSends.Send;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Pure rule tests: no database, no network, no provider. */
class ProviderSendLedgerSettlementTest {
    static final BigDecimal IN = new BigDecimal("0.75"), OUT = new BigDecimal("4.50"), RESERVE = new BigDecimal("0.894912");

    static ExtractionMetadata meta(int sends) {
        return new ExtractionMetadata("m", "v1", "v1", Duration.ofMillis(1), sends, null, null);
    }
    static Send ok(int no, long in, long out) { return new Send(no, true, in, out); }
    static ProviderSendLedger.Settlement settle(List<Send> sends, ExtractionMetadata m) {
        return ProviderSendLedger.settle(sends, m, IN, OUT, RESERVE);
    }

    @Test void oneCompleteSendSettlesFromPinnedRatesRoundedUp() {
        var s = settle(List.of(ok(1, 1, 1)), meta(1));
        assertThat(s.accountingStatus()).isEqualTo("SETTLED");
        assertThat(s.estimatedUsd()).isEqualByComparingTo("0.000006"); // 5.25e-6 rounded UP
        assertThat(s.sends()).isEqualTo(1);
    }

    @Test void twoCompleteSendsAccountForTheSumNotTheLastResponse() {
        var s = settle(List.of(ok(1, 1000, 100), ok(2, 2000, 200)), meta(2));
        assertThat(s.accountingStatus()).isEqualTo("SETTLED");
        assertThat(s.estimatedUsd()).isEqualByComparingTo("0.003600"); // (3000*0.75+300*4.5)/1e6
        assertThat(s.inputTokens()).isEqualTo(3000L);
        assertThat(s.outputTokens()).isEqualTo(300L);
    }

    @Test void failedFirstSendWithKnownUsageIsNotDiscardedButUnknownSecondKeepsReserve() {
        var s = settle(List.of(ok(1, 10, 10), new Send(2, false, null, null)), meta(2));
        assertThat(s.accountingStatus()).isEqualTo("UNKNOWN");
        assertThat(s.estimatedUsd()).isNull();
        assertThat(s.inputTokens()).isNull();
    }

    @Test void missingPartialMalformedOrOutOfBoundUsageStaysUnknown() {
        for (Send bad : List.of(new Send(1, true, null, null), new Send(1, true, 5L, null), new Send(1, true, null, 5L),
                new Send(1, true, -1L, 1L), new Send(1, true, 1L, -1L), new Send(1, true, 400001L, 1L),
                new Send(1, true, 1L, 32769L), new Send(1, false, null, null)))
            assertThat(settle(List.of(bad), meta(1)).accountingStatus()).as(bad.toString()).isEqualTo("UNKNOWN");
    }

    @Test void totalAboveReserveStaysUnknown() {
        // two maximal sends cost 0.894912: exactly the analysis/dialogue reserve, above the monthly reserve
        var maximal = List.of(ok(1, 400000, 32768), ok(2, 400000, 32768));
        assertThat(settle(maximal, meta(2)).estimatedUsd()).isEqualByComparingTo("0.894912");
        var monthly = ProviderSendLedger.settle(maximal, meta(2), IN, OUT, new BigDecimal("0.604608"));
        assertThat(monthly.accountingStatus()).isEqualTo("UNKNOWN");
        assertThat(monthly.estimatedUsd()).isNull();
    }

    @Test void adapterCountMustMatchLedgerAndOrderMustBeContiguous() {
        assertThat(settle(List.of(ok(1, 1, 1)), meta(2)).accountingStatus()).isEqualTo("UNKNOWN");
        assertThat(settle(List.of(ok(1, 1, 1)), null).accountingStatus()).isEqualTo("UNKNOWN");
        assertThat(settle(List.of(ok(2, 1, 1)), meta(1)).accountingStatus()).isEqualTo("UNKNOWN");
    }

    @Test void zeroIsProvenOnlyByAdapterZeroSendsAndEmptyLedger() {
        var zero = settle(List.of(), meta(0));
        assertThat(zero.accountingStatus()).isEqualTo("SETTLED");
        assertThat(zero.estimatedUsd()).isEqualByComparingTo("0");
        // absence of ledger rows alone (crash/expiry, unknown metadata, claimed sends) is NOT proof
        assertThat(settle(List.of(), null).accountingStatus()).isEqualTo("UNKNOWN");
        var claimed = settle(List.of(), meta(1));
        assertThat(claimed.accountingStatus()).isEqualTo("UNKNOWN");
        assertThat(claimed.estimatedUsd()).isNull();
        assertThat(claimed.sends()).isZero();
        assertThat(settle(List.of(), null).sends()).isZero();
        // the persisted count is the ledger count (0), not the adapter's claim
        assertThat(ProviderSendLedger.persisted(meta(1), claimed).sends()).isZero();
        // adapter says zero, ledger says a send may have happened: contradiction stays UNKNOWN
        assertThat(settle(List.of(new Send(1, false, null, null)), meta(0)).accountingStatus()).isEqualTo("UNKNOWN");
    }

    @Test void persistedMetadataCarriesLedgerSendsAndSummedUsageOnlyWhenComplete() {
        var done = settle(List.of(ok(1, 5, 6), ok(2, 7, 8)), meta(2));
        var saved = ProviderSendLedger.persisted(meta(2), done);
        assertThat(saved.sends()).isEqualTo(2);
        assertThat(saved.inputTokens()).isEqualTo(12L);
        assertThat(saved.outputTokens()).isEqualTo(14L);
        var unknown = ProviderSendLedger.persisted(meta(1), settle(List.of(new Send(1, false, null, null)), meta(1)));
        assertThat(unknown.inputTokens()).isNull();
        assertThat(ProviderSendLedger.persisted(null, done)).isNull();
    }
}
