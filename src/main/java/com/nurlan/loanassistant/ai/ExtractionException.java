package com.nurlan.loanassistant.ai;

/** Safe integration failure: provider bodies, source text and original causes are deliberately excluded. */
public final class ExtractionException extends RuntimeException {
    public enum Kind {
        CONFIGURATION, REFUSAL, INCOMPLETE, INVALID_RESPONSE,
        AUTHENTICATION_PERMISSION, RATE_LIMIT, TIMEOUT_CONNECTION, PROVIDER
    }

    private final Kind kind;
    private final ExtractionMetadata metadata;
    private DialogueValidationReason reason = DialogueValidationReason.UNCLASSIFIED;

    public ExtractionException(Kind kind, ExtractionMetadata metadata) {
        this(kind, metadata, false);
    }

    ExtractionException(Kind kind, ExtractionMetadata metadata, boolean businessFacts) {
        super((businessFacts ? "Business facts" : "Monthly revenue") + " extraction failed: " + kind, null, false, true);
        this.kind = kind;
        this.metadata = metadata;
    }

    private ExtractionException(ExtractionMetadata metadata, DialogueValidationReason reason) {
        super("Business facts result capacity exceeded",null,false,true);
        this.kind=Kind.INVALID_RESPONSE; this.metadata=metadata; this.reason=reason;
    }
    /** Dialogue-path INVALID_RESPONSE with an allowlisted internal reason; message, kind and absent cause are unchanged. */
    static ExtractionException invalidDialogue(ExtractionMetadata metadata, DialogueValidationReason reason) {
        return new ExtractionException(Kind.INVALID_RESPONSE, metadata, true, reason);
    }
    private ExtractionException(Kind kind, ExtractionMetadata metadata, boolean businessFacts, DialogueValidationReason reason) {
        this(kind, metadata, businessFacts);
        this.reason = reason == null ? DialogueValidationReason.UNCLASSIFIED : reason;
    }
    static ExtractionException capacity(ExtractionMetadata metadata) { return new ExtractionException(metadata, DialogueValidationReason.UNCLASSIFIED); }
    /** Capacity signalled by the dialogue validator envelope. */
    static ExtractionException dialogueCapacity(ExtractionMetadata metadata) { return new ExtractionException(metadata, DialogueValidationReason.CAPACITY); }
    /** Internal diagnostic only; UNCLASSIFIED for every path that is not instrumented. */
    public DialogueValidationReason reason() { return reason; }
    public Kind kind() { return kind; }
    public ExtractionMetadata metadata() { return metadata; }
}
