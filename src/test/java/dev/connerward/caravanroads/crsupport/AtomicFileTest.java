package dev.connerward.caravanroads.crsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The oracle file is written by the timer thread, the stop hook and (per level) saves that can overlap: every read must see one whole payload. */
class AtomicFileTest {
    private static String payload(int writer, int round) {
        // long enough to span several buffer flushes, with a checksum line so a torn or mixed file is detectable
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 20000; i++) sb.append(writer).append(':').append(round).append(':').append(i).append('\n');
        sb.append("END ").append(writer).append(':').append(round).append('\n');
        return sb.toString();
    }

    private static boolean whole(String s) {
        int end = s.lastIndexOf("END ");
        if (end < 0) return false;
        String tag = s.substring(end + 4).trim();   // writer:round
        return s.equals(payload(Integer.parseInt(tag.split(":")[0]), Integer.parseInt(tag.split(":")[1])));
    }

    @Test void eightWritersOneReaderNeverSeeATornFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("data").resolve("oracle-minecraft_overworld.bin");
        AtomicFile.write(file, os -> os.write(payload(0, 0).getBytes(StandardCharsets.UTF_8)));
        ExecutorService pool = Executors.newFixedThreadPool(9);
        CountDownLatch go = new CountDownLatch(1);
        AtomicBoolean done = new AtomicBoolean();
        List<Future<?>> writers = new ArrayList<>();
        for (int w = 1; w <= 8; w++) {
            final int id = w;
            writers.add(pool.submit(() -> {
                go.await();
                for (int r = 0; r < 25; r++) {
                    byte[] b = payload(id, r).getBytes(StandardCharsets.UTF_8);
                    try { AtomicFile.write(file, os -> { os.write(b, 0, b.length / 2); Thread.yield(); os.write(b, b.length / 2, b.length - b.length / 2); }); }
                    catch (IOException e) { throw new RuntimeException(e); }
                }
                return null;
            }));
        }
        Future<Integer> reader = pool.submit(() -> {
            go.await();
            int reads = 0;
            while (!done.get()) {
                assertTrue(whole(Files.readString(file)), "torn or mixed read");
                reads++;
            }
            return reads;
        });
        go.countDown();
        for (Future<?> f : writers) f.get();
        done.set(true);
        assertTrue(reader.get() > 0);
        pool.shutdown();
        assertTrue(whole(Files.readString(file)));
        try (var s = Files.list(file.getParent())) { assertEquals(1, s.count(), "no temp file left behind"); }
    }

    @Test void aFailedWriteKeepsTheOldFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("o.bin");
        AtomicFile.write(file, os -> os.write("old".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> AtomicFile.write(file, os -> { os.write("new".getBytes(StandardCharsets.UTF_8)); throw new IOException("disk full"); }));
        assertEquals("old", Files.readString(file));
    }
}
