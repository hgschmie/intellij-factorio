package de.softwareforge.factorio;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** The entry Factorio looks up for a discovered module in one installation. */
record ModLocation(ModDiscovery.Mod mod, Path entry, State state) {
    enum State { DIRECT, WRONG_NAME, LINKED, EXTERNAL, OCCUPIED, INVALID_HOME }

    static ModLocation inspect(ModDiscovery.Mod mod, Path modsDirectory) {
        Path entry = modsDirectory.resolve(mod.name());
        if (!modsDirectory.isAbsolute()) return new ModLocation(mod, entry, State.INVALID_HOME);
        Path directory = ModDiscovery.resolveExistingParent(modsDirectory);
        // Discovery resolves the source root, including imports through a symlink.
        if (directory.equals(mod.root().getParent())) {
            boolean matches = mod.root().getFileName().toString().equals(mod.name());
            return new ModLocation(mod, entry, matches ? State.DIRECT : State.WRONG_NAME);
        }
        if (directory.startsWith(mod.root())) return new ModLocation(mod, entry, State.INVALID_HOME);
        if (Files.isSymbolicLink(entry)) {
            try {
                if (Files.isSameFile(entry, mod.root())) return new ModLocation(mod, entry, State.LINKED);
            } catch (IOException ignored) {
                // A broken or inaccessible link belongs to an unknown source.
            }
            return new ModLocation(mod, entry, State.OCCUPIED);
        }
        return new ModLocation(mod, entry, Files.exists(entry, LinkOption.NOFOLLOW_LINKS)
            ? State.OCCUPIED : State.EXTERNAL);
    }

    /** Recheck the saved identity and destination immediately before changing a link. */
    void setLinked(boolean link) throws IOException {
        var current = ModDiscovery.read(mod.module(), mod.root());
        if (!current.name().equals(mod.name()) || !current.root().equals(mod.root())) {
            throw new IOException("The mod has changed. Check info.json and try again.");
        }
        changeLink(current, entry.getParent(), link);
    }

    private static synchronized void changeLink(ModDiscovery.Mod mod, Path directory, boolean link) throws IOException {
        var location = inspect(mod, directory);
        Path entry = location.entry();
        if (link && location.state() == State.EXTERNAL) {
            Files.createDirectories(directory);
            Files.createSymbolicLink(entry, mod.root());
        } else if (!link && location.state() == State.LINKED) {
            Files.delete(entry);
        } else {
            throw new IOException("The entry at " + entry + " cannot be " + (link ? "created" : "removed") + " for this mod.");
        }
    }
}
