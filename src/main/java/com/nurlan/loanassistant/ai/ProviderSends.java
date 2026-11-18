package com.nurlan.loanassistant.ai;

import java.util.function.Supplier;

/**
 * Thread-bound per-send recorder. The services bind it around one synchronous adapter call; the adapter
 * calls {@link #current()} before each possible send. No binding (DEMO, unit tests of an adapter alone)
 * means nothing is recorded, and in REAL mode a missing record can only lead to UNKNOWN, never to zero.
 */
public final class ProviderSends {
    private ProviderSends() {}

    public interface Recorder {
        /** Durably record (committed) that send {@code sendNo} may happen; false means: do NOT send. */
        boolean begin(int sendNo);
        /** Record the response of a send. Null counts mean unavailable usage. */
        void responded(int sendNo, Long inputTokens, Long outputTokens);
    }

    /** One persisted send. {@code responded} false means the outcome was never established. */
    public record Send(int sendNo, boolean responded, Long inputTokens, Long outputTokens) {}

    private static final ThreadLocal<Recorder> CURRENT = new ThreadLocal<>();

    public static Recorder current() { return CURRENT.get(); }

    public static <T> T bind(Recorder recorder, Supplier<T> call) {
        Recorder previous = CURRENT.get();
        CURRENT.set(recorder);
        try { return call.get(); }
        finally { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); }
    }
}
