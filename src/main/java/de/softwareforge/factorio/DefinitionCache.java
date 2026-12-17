package de.softwareforge.factorio;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.util.io.FileUtil;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import static java.nio.file.StandardOpenOption.*;

/** Publishes complete caches atomically and keeps generated libraries in use until project close. */
@Service(Service.Level.PROJECT)
public final class DefinitionCache implements Disposable {
    final ReentrantLock generation = new ReentrantLock();
    private final Map<Path, FileChannel> inUse = new ConcurrentHashMap<>();
    private boolean cleaned;
    private boolean disposed;

    interface Builder {
        void build(Path staging) throws Exception;
    }

    static void publish(Path target, String version, Builder builder) throws Exception {
        Path parent = Files.createDirectories(target.getParent());
        Path work = Files.createTempDirectory(parent, "api-staging-");
        try {
            Path staging = Files.createDirectory(work.resolve("new"));
            builder.build(staging);
            Files.writeString(staging.resolve("complete"), version);
            // Serialize only the final check and renames. Another IDE may have finished first.
            try (var channel = FileChannel.open(parent.resolve(".publish.lock"), CREATE, WRITE, LinkOption.NOFOLLOW_LINKS);
                 var lock = channel.lock()) {
                if (Files.isRegularFile(target.resolve("complete"))) return;
                if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
                    Files.move(target, work.resolve("incomplete"), StandardCopyOption.ATOMIC_MOVE);
                }
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            }
        } finally {
            FileUtil.delete(work.toFile());
        }
    }

    /** A shared lock protects this library even if another IDE is pruning the same cache. */
    void use(Path library, Runnable checkCanceled) throws IOException, InterruptedException {
        if (inUse.containsKey(library)) return;
        Files.createDirectories(library.getParent());
        Path marker = library.resolveSibling(library.getFileName() + ".use");
        FileChannel channel = FileChannel.open(marker, CREATE, READ, WRITE, LinkOption.NOFOLLOW_LINKS);
        try {
            // On POSIX, closing the descriptor used to update the timestamp can drop our process's locks.
            Files.setLastModifiedTime(marker, FileTime.from(Instant.now()));
            while (channel.tryLock(0, Long.MAX_VALUE, true) == null) {
                checkCanceled.run();
                Thread.sleep(100);
            }
            synchronized (this) {
                if (disposed) throw new ProcessCanceledException();
                inUse.put(library, channel);
            }
        } finally {
            if (inUse.get(library) != channel) channel.close();
        }
    }

    // Older plugins can still use unmarked entries and unprefixed dependency folders.
    void prune(Path cache) {
        if (cleaned) return;
        cleaned = true;
        var cutoff = Instant.now().minus(Duration.ofDays(30));
        prune(cache, "api-", cutoff);
        prune(cache.resolve("dependencies"), "zip-", cutoff);
    }

    private void prune(Path cache, String prefix, Instant cutoff) {
        try (var markers = Files.newDirectoryStream(cache, prefix + "*.use")) {
            for (Path marker : markers) {
                String name = marker.getFileName().toString();
                if (!name.matches(prefix + "[0-9a-f]{24}\\.use")) continue;
                Path library = cache.resolve(name.substring(0, name.length() - 4));
                if (inUse.containsKey(library) || !Files.isDirectory(library, LinkOption.NOFOLLOW_LINKS)
                        || !Files.isRegularFile(library.resolve("complete"), LinkOption.NOFOLLOW_LINKS)) continue;
                try (var channel = FileChannel.open(marker, WRITE, LinkOption.NOFOLLOW_LINKS);
                     var lock = channel.tryLock()) {
                    if (lock != null && Files.getLastModifiedTime(marker).toInstant().isBefore(cutoff)) {
                        // If cleanup is interrupted, the next setup must rebuild the partial entry.
                        Files.delete(library.resolve("complete"));
                        FileUtil.delete(library.toFile());
                    }
                } catch (IOException | OverlappingFileLockException ignored) {
                    // Busy entries can wait until a later project open.
                }
            }
        } catch (IOException ignored) {
            // Cache maintenance must not prevent language service startup.
        }
    }

    @Override public synchronized void dispose() {
        disposed = true;
        for (var channel : inUse.values()) {
            try { channel.close(); } catch (IOException ignored) {}
        }
        inUse.clear();
    }
}
