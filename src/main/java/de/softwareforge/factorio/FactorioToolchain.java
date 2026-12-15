package de.softwareforge.factorio;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import java.nio.file.Files;
import java.nio.file.Path;

@Service(Service.Level.APP)
@State(name = "FactorioToolchain", storages = @Storage(value = "factorioToolchain.xml", roamingType = RoamingType.DISABLED))
public final class FactorioToolchain implements PersistentStateComponent<FactorioToolchain.Paths> {
    public static class Paths {
        public String node = "";
        public String factorio = "";
        public String apiDocs = "";
        public String cli = "";
        public String commandPath = "";

        void copyTo(Paths target) {
            target.node = node;
            target.factorio = factorio;
            target.apiDocs = apiDocs;
            target.cli = cli;
            target.commandPath = commandPath;
        }

        Paths withDefaults(Paths defaults) {
            Paths result = new Paths();
            result.node = node.isBlank() ? defaults.node : node;
            result.factorio = factorio.isBlank() ? defaults.factorio : factorio;
            result.apiDocs = apiDocs.isBlank() ? defaults.apiDocs : apiDocs;
            result.cli = cli.isBlank() ? defaults.cli : cli;
            result.commandPath = commandPath.isBlank() ? defaults.commandPath : commandPath;
            return result;
        }

        /** Resolves the API docs override or the doc-html directory in the game installation. */
        Path apiDocsDirectory() {
            if (!apiDocs.isBlank()) return Path.of(apiDocs);
            Path executableDir = Path.of(factorio).toAbsolutePath().normalize().getParent();
            // Windows and Linux place the executable in bin/x64, macOS in Contents/MacOS.
            Path installRoot = executableDir.endsWith(Path.of("bin", "x64"))
                ? executableDir.resolve("../..") : executableDir.resolve("..");
            return installRoot.resolve("doc-html").normalize();
        }
    }

    private Paths defaults;
    private static final Paths detected = new Paths();
    static {
        detected.node = detect("/opt/homebrew/bin/node", "/usr/local/bin/node", "node");
        detected.factorio = detect("/Applications/factorio.app/Contents/MacOS/factorio", "factorio");
    }

    private static String detect(String... paths) {
        for (String path : paths) if (Files.isExecutable(Path.of(path))) return path;
        return paths[paths.length - 1];
    }

    static FactorioToolchain get() {
        return ApplicationManager.getApplication().getService(FactorioToolchain.class);
    }

    @Override public synchronized Paths getState() { return defaults; }
    @Override public synchronized void loadState(Paths state) { defaults = state; }

    // Older versions stored the welcome-screen toolchain in IntelliJ's default project.
    synchronized Paths ideDefaults() {
        if (defaults != null) return defaults.withDefaults(detected);
        var legacy = FactorioSettings.get(ProjectManager.getInstance().getDefaultProject());
        return legacy.withDefaults(detected);
    }

    static Paths forProject(Project project) {
        Paths defaults = get().ideDefaults();
        return project == null || project.isDefault() ? defaults : FactorioSettings.get(project).withDefaults(defaults);
    }

    void applyDefaults(Paths values) {
        loadState(values);
        // New projects must inherit future edits rather than receive the old template values.
        new Paths().copyTo(FactorioSettings.get(ProjectManager.getInstance().getDefaultProject()));
        for (Project open : ProjectManager.getInstance().getOpenProjects()) {
            if (!open.isDisposed()) FactorioModules.get(open).schedule();
        }
    }
}
