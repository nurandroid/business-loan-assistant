package com.nurlan.loanassistant.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
    /** The existing raw HTTP response limit; the bytes written per file, in either format, never exceed it. */
    static final int MAX_BYTES = 2097152;
    private static final Logger LOG = LoggerFactory.getLogger(DialogueOutputCapture.class);
    private static final DialogueOutputCapture DISABLED = new DialogueOutputCapture(null);

    /** The resolved (real) destination: symbolic links and junctions are already followed. */
    private final Path directory;
    private final TempWriter writer;

    /** Writes and closes the temporary file; a seam so a regression can fail after some bytes are written. */
    interface TempWriter { void write(Path temp, byte[] bytes) throws IOException; }

    private static final TempWriter FILE_WRITER = (temp, bytes) ->
            Files.write(temp, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);

    private DialogueOutputCapture(Path directory) { this(directory, FILE_WRITER); }

    private DialogueOutputCapture(Path directory, TempWriter writer) { this.directory = directory; this.writer = writer; }

    /** Test seam: as {@link #enabled(Path)} with a replacement temporary-file writer. */
    static DialogueOutputCapture enabled(Path configured, TempWriter writer) {
        return new DialogueOutputCapture(enabled(configured).directory, writer);
    }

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

    static boolean hasUnpairedSurrogate(String text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1))) i++;
                else return true;
            } else if (Character.isLowSurrogate(ch)) return true;
        }
        return false;
    }

    /** Every UTF-16 code unit as two little-endian bytes, without a byte-order mark. */
    static byte[] utf16le(String text) {
        byte[] bytes = new byte[text.length() * 2];
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            bytes[2 * i] = (byte) ch;
            bytes[2 * i + 1] = (byte) (ch >>> 8);
        }
        return bytes;
    }

    /** Best effort; only trusted metadata is used in the file name and in the safe diagnostic. */
    void captureRejected(String text, FactDialogueInput input, DialogueValidationReason reason) {
        if (directory == null || text == null) return;
        try {
            // Well-formed text is saved as plain UTF-8 (.txt). Text with an unpaired UTF-16 code unit cannot be encoded
            // as UTF-8 without substitution, so it is saved as raw UTF-16LE code units (.utf16le.bin): reversible and
            // clearly identified. Nothing is ever written in an altered form.
            boolean raw = hasUnpairedSurrogate(text);
            byte[] bytes = raw ? utf16le(text) : text.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_BYTES) return;
            // The destination may have been replaced after startup: write only where it still resolves to the checked path.
            if (!directory.toRealPath().equals(directory)) throw new IOException("destination changed");
            String name = input.attemptId() + "-round" + input.expectedRound() + "-" + reason.name() + "-"
                    + UUID.randomUUID() + (raw ? ".utf16le.bin" : ".txt");
            // Write and close a temporary file in the validated directory, then rename it atomically: an interrupted
            // write never leaves an incomplete file under a final capture name.
            Path temp = directory.resolve(".capture-" + UUID.randomUUID() + ".tmp");
            try {
                writer.write(temp, bytes);
                Files.move(temp, directory.resolve(name), StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException | RuntimeException failed) {
                try { Files.deleteIfExists(temp); } catch (IOException | RuntimeException ignored) { /* best effort */ }
                throw failed;
            }
        } catch (IOException | RuntimeException failed) {
            // Safe metadata only: no path, no exception message, no payload.
            LOG.warn("Evaluation output capture failed for attempt {} round {} reason {}",
                    input.attemptId(), input.expectedRound(), reason.name());
        }
    }
}
