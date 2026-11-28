package com.nurlan.loanassistant.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/**
 * Evaluation-only capture of a dialogue model output that reached Java validation and was rejected as
 * INVALID_RESPONSE. Disabled by default; enabled only by explicit server configuration in an isolated REAL
 * evaluation environment with fictional data. Writes the exact text to a local directory outside Git, never to
 * the database, API, logs or review packages. A write failure never changes the validation outcome.
 */
public final class DialogueOutputCapture {
    /** Same bound as the dialogue validator's raw JSON text limit. */
    static final int MAX_CHARS = 262144;
    private static final Logger LOG = LoggerFactory.getLogger(DialogueOutputCapture.class);
    private static final DialogueOutputCapture DISABLED = new DialogueOutputCapture(null);

    private final Path directory;

    private DialogueOutputCapture(Path directory) { this.directory = directory; }

    public static DialogueOutputCapture disabled() { return DISABLED; }

    /** Fails startup, with no path in the message, when the directory is not usable for evaluation capture. */
    public static DialogueOutputCapture enabled(Path directory) {
        if (directory == null || !directory.isAbsolute() || !Files.isDirectory(directory) || !Files.isWritable(directory)
                || insideGitCheckout(directory))
            throw new IllegalStateException("Evaluation output capture requires an existing writable absolute directory outside Git");
        return new DialogueOutputCapture(directory.toAbsolutePath().normalize());
    }

    public boolean isEnabled() { return directory != null; }

    private static boolean insideGitCheckout(Path directory) {
        for (Path p = directory.toAbsolutePath().normalize(); p != null; p = p.getParent())
            if (Files.exists(p.resolve(".git"))) return true;
        return false;
    }

    /** Best effort; only trusted metadata is used in the file name and in the safe diagnostic. */
    void captureRejected(String text, FactDialogueInput input, DialogueValidationReason reason) {
        if (directory == null || text == null || text.length() > MAX_CHARS) return;
        try {
            String name = input.attemptId() + "-round" + input.expectedRound() + "-" + reason.name() + "-"
                    + UUID.randomUUID() + ".txt";
            Files.write(directory.resolve(name), text.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (IOException | RuntimeException failed) {
            // Safe metadata only: no path, no exception message, no payload.
            LOG.warn("Evaluation output capture failed for attempt {} round {} reason {}",
                    input.attemptId(), input.expectedRound(), reason.name());
        }
    }
}
