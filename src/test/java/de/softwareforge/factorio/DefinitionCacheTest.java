package de.softwareforge.factorio;

import com.intellij.openapi.progress.ProcessCanceledException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class DefinitionCacheTest {
    @TempDir Path cache;

    @Test void failureAndCancellationDiscardOnlyThisRunsStagingDirectory() throws Exception {
        Path target = cache.resolve("api-target");
        Path other = Files.createDirectory(cache.resolve("api-staging-another"));
        assertThrows(IOException.class, () -> DefinitionCache.publish(target, "1", staging -> {
            Files.writeString(staging.resolve("partial"), "incomplete");
            throw new IOException("generator failed");
        }));
        assertThrows(ProcessCanceledException.class, () -> DefinitionCache.publish(target, "1", staging -> {
            throw new ProcessCanceledException();
        }));
        try (var entries = Files.list(cache)) {
            assertEquals(List.of(other), entries.toList());
        }
    }

    @Test void replacesIncompleteApiLibrary() throws Exception {
        verifyRecovery(cache.resolve("api-" + "a".repeat(24)));
    }

    @Test void replacesIncompleteLegacyDependency() throws Exception {
        verifyRecovery(cache.resolve("dependencies").resolve("b".repeat(24)));
    }

    private void verifyRecovery(Path target) throws Exception {
        Files.createDirectories(target.resolve("partial"));
        Files.writeString(target.resolve("partial/stale.lua"), "interrupted");
        DefinitionCache.publish(target, "ok", staging -> Files.writeString(staging.resolve("data"), "fresh"));
        assertEquals("fresh", Files.readString(target.resolve("data")));
        assertEquals("ok", Files.readString(target.resolve("complete")));
        assertFalse(Files.exists(target.resolve("partial")));
    }

    @Test void concurrentPublisherKeepsTheFirstCompleteResult() throws Exception {
        Path target = cache.resolve("api-target");
        Files.createDirectories(target.resolve("partial"));
        DefinitionCache.publish(target, "outer", staging -> {
            DefinitionCache.publish(target, "inner", inner -> Files.writeString(inner.resolve("data"), "winner"));
            Files.writeString(staging.resolve("data"), "loser");
        });
        assertEquals("winner", Files.readString(target.resolve("data")));
        assertEquals("inner", Files.readString(target.resolve("complete")));
    }

    @Test void anotherProcessCannotLockALibraryUntilProjectClose() throws Exception {
        var holder = new DefinitionCache();
        Path busy = library("5");
        Path marker = cache.resolve(busy.getFileName() + ".use");
        String resource = LockProbe.class.getName().replace('.', '/') + ".class";
        Path probe = cache.resolve(resource);
        Files.createDirectories(probe.getParent());
        try (var bytes = LockProbe.class.getResourceAsStream("/" + resource)) {
            Files.copy(bytes, probe);
        }
        try {
            holder.use(busy, () -> {});
            assertFalse(canLockInAnotherProcess(marker));
        } finally {
            holder.dispose();
        }
        assertTrue(canLockInAnotherProcess(marker));
    }

    // An overlapping lock in this JVM alone would also pass if the OS lock had been lost.
    private boolean canLockInAnotherProcess(Path marker) throws Exception {
        var probe = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", cache.toString(), LockProbe.class.getName(), marker.toString())
            .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            assertTrue(probe.waitFor(10, TimeUnit.SECONDS));
            assertEquals(0, probe.exitValue());
            return Boolean.parseBoolean(probe.inputReader().readLine());
        } finally {
            probe.destroyForcibly();
        }
    }

    public static class LockProbe {
        public static void main(String[] args) throws IOException {
            try (var channel = FileChannel.open(Path.of(args[0]), StandardOpenOption.WRITE);
                 var lock = channel.tryLock()) {
                System.out.println(lock != null);
            }
        }
    }

    @Test void pruneLeavesActiveRecentAndUnmanagedLibrariesAlone() throws Exception {
        var holder = new DefinitionCache();
        var cleaner = new DefinitionCache();
        var expired = FileTime.from(Instant.now().minus(45, ChronoUnit.DAYS));
        var old = library("1");
        var busy = library("2");
        var recent = library("3");
        var legacy = library("4");
        Path deps = Files.createDirectories(cache.resolve("dependencies"));
        Path oldZip = deps.resolve("zip-" + "a".repeat(24));
        Path busyZip = deps.resolve("zip-" + "b".repeat(24));
        Path legacyZip = deps.resolve("c".repeat(24));
        try {
            for (var zip : List.of(oldZip, busyZip, legacyZip)) {
                DefinitionCache.publish(zip, "ok", dir -> Files.createDirectory(dir.resolve("helper")));
                Files.setLastModifiedTime(Files.createFile(deps.resolve(zip.getFileName() + ".use")), expired);
            }
            holder.use(busyZip, () -> {});
            Files.setLastModifiedTime(deps.resolve(busyZip.getFileName() + ".use"), expired);
            holder.use(busy, () -> {});
            Files.setLastModifiedTime(cache.resolve(busy.getFileName() + ".use"), expired);
            Files.createFile(cache.resolve(recent.getFileName() + ".use"));
            Files.setLastModifiedTime(Files.createFile(cache.resolve(old.getFileName() + ".use")), expired);
            cleaner.prune(cache);
            assertFalse(Files.exists(old));
            assertFalse(Files.exists(oldZip));
            for (Path preserved : List.of(busy, recent, legacy, busyZip, legacyZip)) assertTrue(Files.isDirectory(preserved));
        } finally {
            holder.dispose();
            cleaner.dispose();
        }
    }

    private Path library(String digit) throws Exception {
        Path library = cache.resolve("api-" + digit.repeat(24));
        DefinitionCache.publish(library, "1", dir -> Files.createDirectories(dir.resolve("factorio/library")));
        return library;
    }
}
