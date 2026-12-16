package de.softwareforge.factorio;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** A named game installation. Empty directory overrides follow the selected executable. */
public final class FactorioInstallation {
    // Steam needs the game ID to keep a direct launch attached to the caller's stdio.
    static final Map<String, String> GAME_ENVIRONMENT = Map.of("SteamAppId", "427520");
    public String id = "", name = "", factorio = "", apiDocs = "", data = "", home = "";

    static FactorioInstallation create(String name, String binary) {
        var installation = new FactorioInstallation();
        installation.id = UUID.randomUUID().toString();
        installation.name = name;
        installation.factorio = binary;
        return installation;
    }

    @Override public String toString() { return name; }

    static Path root(String binary) {
        Path parent = Path.of(binary).toAbsolutePath().normalize().getParent();
        if (parent == null) return Path.of(binary).toAbsolutePath();
        if (parent.endsWith(Path.of("bin", "x64"))) return parent.resolve("../..").normalize();
        return parent.resolve("..").normalize();
    }

    static Path defaultHome(String binary) {
        Path root = root(binary);
        // Portable archives keep user files alongside data; this also works before first launch.
        Path cfg = root.resolve("config-path.cfg");
        if (root.endsWith("Contents")) cfg = root.resolve("../config-path.cfg").normalize();
        if (Files.isRegularFile(cfg)) {
            try (var lines = Files.lines(cfg)) {
                if (lines.anyMatch(line -> line.trim().matches("(?i)use-system-read-write-data-directories\\s*=\\s*false"))) return root;
            } catch (IOException ignored) { /* Use the platform default. */ }
        } else if (Files.isDirectory(root.resolve("mods"))) return root;
        Path user = Path.of(System.getProperty("user.home"));
        if (com.intellij.openapi.util.SystemInfo.isMac) return user.resolve("Library/Application Support/factorio");
        if (com.intellij.openapi.util.SystemInfo.isWindows)
            return Path.of(System.getenv().getOrDefault("APPDATA", user.resolve("AppData/Roaming").toString())).resolve("Factorio");
        return user.resolve(".factorio");
    }

    static List<FactorioInstallation> discover() {
        Path user = Path.of(System.getProperty("user.home"));
        if (com.intellij.openapi.util.SystemInfo.isMac)
            return discover("factorio.app/Contents/MacOS/factorio", List.of(Path.of("/Applications"), user.resolve("Applications")), List.of(user.resolve("Library/Application Support/Steam")));
        if (com.intellij.openapi.util.SystemInfo.isWindows) {
            Path programs = Path.of(System.getenv().getOrDefault("ProgramFiles", "C:/Program Files"));
            Path x86 = Path.of(System.getenv().getOrDefault("ProgramFiles(x86)", "C:/Program Files (x86)"));
            return discover("bin/x64/factorio.exe", List.of(programs.resolve("Factorio")), List.of(x86.resolve("Steam"), programs.resolve("Steam")));
        }
        return discover("bin/x64/factorio", List.of(user.resolve(".factorio"), user.resolve("factorio"), Path.of("/opt/factorio")),
            List.of(user.resolve(".steam/steam"), user.resolve(".local/share/Steam")));
    }

    private static final Pattern LIBRARY = Pattern.compile("\"path\"\\s+\"([^\"\\r\\n]+)\"", Pattern.CASE_INSENSITIVE);

    static List<FactorioInstallation> discover(String executable, List<Path> standalone, List<Path> steam) {
        Map<Path, FactorioInstallation> found = new LinkedHashMap<>();
        for (Path root : standalone) add(found, root.resolve(executable), "Factorio");
        var libraries = new LinkedHashSet<>(steam);
        for (Path root : steam) {
            Path manifest = root.resolve("steamapps/libraryfolders.vdf");
            if (!Files.isRegularFile(manifest)) continue;
            try {
                var matcher = LIBRARY.matcher(Files.readString(manifest));
                while (matcher.find()) {
                    try { libraries.add(Path.of(matcher.group(1).replace("\\\\", "\\"))); }
                    catch (InvalidPathException ignored) { /* Skip a malformed library entry. */ }
                }
            } catch (IOException ignored) { /* The primary library is still available. */ }
        }
        for (Path root : libraries) add(found, root.resolve("steamapps/common/Factorio").resolve(executable), "Factorio (Steam)");
        return new ArrayList<>(found.values());
    }

    private static void add(Map<Path, FactorioInstallation> found, Path file, String name) {
        if (!Files.isRegularFile(file)) return;
        try {
            Path path = file.toRealPath();
            if (found.containsKey(path)) return;
            if (found.values().stream().anyMatch(item -> item.name.equals(name))) {
                found.put(path, create(name + " (" + path + ")", path.toString()));
            } else found.put(path, create(name, path.toString()));
        } catch (IOException ignored) { /* The installation may be on a disconnected volume. */ }
    }
}
