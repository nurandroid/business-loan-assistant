package com.nurlan.loanassistant.ai;

/**
 * Provider response contract of one fact-dialogue operation. Chosen by the server from the storage
 * generation, never by the model or the caller of the public API.
 */
public enum FactDialogueContract {
    /**
     * Before the topic migration (V12): the provider proposes facts plus a question and a readiness flag, and the
     * server publishes them. Kept so a pre-V12 database continues to use its original instruction and schema.
     */
    QUESTION_AND_READINESS("v4", "v1", "fact-dialogue-instruction-v4.txt", "fact-dialogue-schema-v1.json", "fact_dialogue_v1"),
    /**
     * V12 and later: the provider returns only the four facts with evidence. Java selects the topic, the fixed
     * question wording and the move to the summary (ClarificationPlanner).
     */
    FACTS_ONLY("v5", "v2", "fact-dialogue-instruction-v5.txt", "fact-dialogue-schema-v2.json", "fact_dialogue_v2");

    private final String instructionVersion;
    private final String schemaVersion;
    private final String instructionResource;
    private final String schemaResource;
    private final String formatName;

    FactDialogueContract(String instructionVersion, String schemaVersion, String instructionResource,
                         String schemaResource, String formatName) {
        this.instructionVersion = instructionVersion;
        this.schemaVersion = schemaVersion;
        this.instructionResource = instructionResource;
        this.schemaResource = schemaResource;
        this.formatName = formatName;
    }

    public String instructionVersion() { return instructionVersion; }
    public String schemaVersion() { return schemaVersion; }
    String instructionResource() { return instructionResource; }
    String schemaResource() { return schemaResource; }
    String formatName() { return formatName; }
}
