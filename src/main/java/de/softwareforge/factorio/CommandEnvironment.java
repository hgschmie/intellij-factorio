package de.softwareforge.factorio;

import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.util.EnvironmentUtil;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.*;

/** FMTK commands and release previews share IntelliJ's shell environment. */
final class CommandEnvironment {
    private CommandEnvironment() {}
    // Look up optional tools on FMTK's Command PATH even when Node itself is missing.
    static Optional<Path> findTool(String name, String pathOverride) {
        var env = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        env.putAll(environment(pathOverride));
        String[] suffixes = java.io.File.pathSeparatorChar == ';'
            ? (";" + env.getOrDefault("PATHEXT", ".EXE;.COM;.BAT;.CMD")).split(";") : new String[]{""};
        for (String directory : env.getOrDefault("PATH", "").split(java.io.File.pathSeparator)) {
            try {
                Path dir = Path.of(directory);
                if (!dir.isAbsolute()) continue;
                for (String suffix : suffixes) {
                    Path file = dir.resolve(name + suffix);
                    if (Files.isRegularFile(file) && Files.isExecutable(file)) return Optional.of(file);
                }
            } catch (InvalidPathException ignored) {
                // A malformed PATH entry must not hide tools in later directories.
            }
        }
        return Optional.empty();
    }
    static Map<String,String> environment(String pathOverride) {
        var env = new HashMap<>(EnvironmentUtil.getEnvironmentMap());
        if (!pathOverride.isBlank()) {
            env.keySet().removeIf(key -> key.equalsIgnoreCase("PATH"));
            env.put("PATH", pathOverride.trim());
        }
        return env;
    }
    static GeneralCommandLine command(List<String> command, Path cwd, Map<String,String> env) {
        return new GeneralCommandLine(command).withWorkDirectory(cwd.toFile())
            .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.NONE)
            .withEnvironment(env).withCharset(java.nio.charset.StandardCharsets.UTF_8);
    }
}
