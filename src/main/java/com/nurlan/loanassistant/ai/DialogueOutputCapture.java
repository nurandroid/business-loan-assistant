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
 * INVALID_RESPONSE (any allowlisted reason, including CAPACITY and TEXT_BOUNDS). Disabled by default; enabled only by
 * explicit server configuration in an isolated REAL evaluation environment with fictional data. Writes the exact text
 * to a local directory outside Git, never to the database, API, logs or review packages. A write failure never changes
 * the validation outcome. Responses rejected before output text reaches the validator are outside this class.
 */
public final class DialogueOutputCapture {
    /** The existing raw HTTP response limit; the UTF-8 size of the saved text never exceeds it. */
    static final int MAX_BYTES = 2097152;
    private static final Logger LOG = LoggerFactory.getLogger(DialogueOutputCapture.class);
    private static final DialogueOutputCapture DISABLED = new DialogueOutputCapture(null);

    /** The resolved (real) destination: symbolic links and junctions are already followed. */
    private final Path directory;

    private DialogueOutputCapture(Path directory) { this.directory = directory; }

    public static DialogueOutputCapture disabled() { return DISABLED; }

    /** Fails startup, with no path in the message, when the directory is not usable for evaluation capture. */
    public static DialogueOutputCapture enabled(Path configured) {
        try {
            if (configured == null || !configured.isAbsolute() || !Files.isDirectory(configured)) throw unusable();
            // Decide on the actual destination, never on the configured spelling.
            Path real = configured.toRealPath();
            if (!Files.isDirectory(real) || !Files.isWritable(real) || insideGitCheckout(real)) throw unusable();
            return new DialogueOutputCapture(real);
        } catch (IOException | RuntimeException failed) {
            throw unusable();
        }
    }

    private static IllegalStateException unusable() {
        return new IllegalStateException("Evaluation output capture requires an existing writable absolute directory outside Git");
    }

    public boolean isEnabled() { return directory != null; }

    private static boolean insideGitCheckout(Path real) {
        for (Path p = real; p != null; p = p.getParent())
            if (Files.exists(p.resolve(".git"))) return true;
        return false;
    }

    /** Best effort; only trusted metadata is used in the file name and in the safe diagnostic. */
    void captureRejected(String text, FactDialogueInput input, DialogueValidationReason reason) {
        if (directory == null || text == null) return;
        try {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_BYTES) return;
            // The destination may have been replaced after startup: write only where it still resolves to the checked path.
            if (!directory.toRealPath().equals(directory)) throw new IOException("destination changed");
            String name = input.attemptId() + "-round" + input.expectedRound() + "-" + reason.name() + "-"
                    + UUID.randomUUID() + ".txt";
            Files.write(directory.resolve(name), bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (IOException | RuntimeException failed) {
            // Safe metadata only: no path, no exception message, no payload.
            LOG.warn("Evaluation output capture failed for attempt {} round {} reason {}",
                    input.attemptId(), input.expectedRound(), reason.name());
        }
    }
}
