package com.nurlan.loanassistant.ai;

/** Safe integration failure: provider bodies, source text and original causes are deliberately excluded. */
public final class ExtractionException extends RuntimeException {
    public enum Kind {
        CONFIGURATION, REFUSAL, INCOMPLETE, INVALID_RESPONSE,
        AUTHENTICATION_PERMISSION, RATE_LIMIT, TIMEOUT_CONNECTION, PROVIDER
    }

    private final Kind kind;
    private final ExtractionMetadata metadata;

    public ExtractionException(Kind kind, ExtractionMetadata metadata) {
        this(kind, metadata, false);
    }

    ExtractionException(Kind kind, ExtractionMetadata metadata, boolean businessFacts) {
        super((businessFacts ? "Business facts" : "Monthly revenue") + " extraction failed: " + kind, null, false, true);
        this.kind = kind;
        this.metadata = metadata;
    }

    private ExtractionException(ExtractionMetadata metadata) {
        super("Business facts result capacity exceeded",null,false,true);
        this.kind=Kind.INVALID_RESPONSE; this.metadata=metadata;
    }
    static ExtractionException capacity(ExtractionMetadata metadata) { return new ExtractionException(metadata); }
    public Kind kind() { return kind; }
    public ExtractionMetadata metadata() { return metadata; }
}
