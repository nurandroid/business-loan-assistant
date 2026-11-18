package com.nurlan.loanassistant;

import com.nurlan.loanassistant.ai.ProviderSends;

/**
 * Test-adapter helper: a stub standing in for the provider adapter reports its possible sends through the
 * same recorder the real adapter uses. Tolerates "no recorder bound" (DEMO mode). No network is involved.
 */
public final class StubSends {
    private StubSends() {}

    /** A send that started and responded; null counts mean the response carried no usage. */
    public static void send(int no, Long in, Long out) {
        var recorder = ProviderSends.current();
        if (recorder == null) return;
        if (!recorder.begin(no)) throw new IllegalStateException("send record rejected");
        recorder.responded(no, in, out);
    }

    /** A send that may have reached the provider but whose outcome was never established. */
    public static void started(int no) {
        var recorder = ProviderSends.current();
        if (recorder != null && !recorder.begin(no)) throw new IllegalStateException("send record rejected");
    }
}
