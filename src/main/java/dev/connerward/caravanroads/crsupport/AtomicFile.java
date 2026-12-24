package dev.connerward.caravanroads.crsupport;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Whole-file writes that a reader or a crash sees either old or new, safe to call from any thread (no dependencies, so it is testable alone). */
final class AtomicFile {
    private AtomicFile() {}

    /** A body written into the stream of {@link #write}. */
    interface Body {
        void write(OutputStream out) throws IOException;
    }

    /** One lock per target file: writers of one file queue, writers of other files and everything else never wait on a write. */
    private static final Map<Path, Object> LOCKS = new ConcurrentHashMap<>();

    /**
     * Temp file next to the target, forced to disk, then moved over it (atomic where the file system can). Serialised per file, so the timer thread and
     * the stop hook (or two saves racing on one file) cannot interleave on the shared ".tmp" name. A body that throws leaves the old file in place.
     */
    static void write(Path file, Body body) throws IOException {
        Object lock = LOCKS.computeIfAbsent(file.toAbsolutePath().normalize(), k -> new Object());
        synchronized (lock) {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                OutputStream os = Channels.newOutputStream(ch);
                body.write(os);
                os.flush();
                ch.force(true);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
