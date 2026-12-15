package de.softwareforge.factorio;

import com.intellij.openapi.components.*;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

@Service(Service.Level.PROJECT)
@State(name = "FactorioToolkit", storages = @Storage(StoragePathMacros.WORKSPACE_FILE))
public final class FactorioSettings implements PersistentStateComponent<FactorioSettings.Data> {
    public static class Data {
        public boolean enabled; // Legacy serialized setting.
        public String serviceMode = "AUTO";
        public int schemaVersion = 0;
        public String node = detect("/opt/homebrew/bin/node", "/usr/local/bin/node", "node");
        public String factorio = detect("/Applications/factorio.app/Contents/MacOS/factorio", "factorio");
        public String cli = "";
        public String commandPath = "";
        public String publishAuthorName = "";
        public String publishAuthorEmail = "";
        public boolean hideDebugAddresses;
        public String lastProfileDirectory = "";
        public String activeMod = "";
        public String dependencies = "";
        public String apiDocs = "";
        public String libraryIgnoreDir = FactorioLibrary.IGNORE_DIR;
        public String libraryIgnoreGlobs = FactorioLibrary.IGNORE_GLOBS;
        public String packageConfig = "";

        /** Resolves the API docs override or the doc-html directory in the game installation. */
        Path apiDocsDirectory() {
            if (!apiDocs.isBlank()) return Path.of(apiDocs);
            Path executableDir = Path.of(factorio).toAbsolutePath().normalize().getParent();
            // Windows and Linux place the executable in bin/x64, macOS in Contents/MacOS.
            Path installRoot = executableDir.endsWith(Path.of("bin", "x64"))
                ? executableDir.resolve("../..") : executableDir.resolve("..");
            return installRoot.resolve("doc-html").normalize();
        }

        private static String detect(String... paths) {
            for (String path : paths) if (java.nio.file.Files.isExecutable(java.nio.file.Path.of(path))) return path;
            return paths[paths.length - 1];
        }
    }
    private Data data = fresh();
    private static Data fresh() { var d=new Data(); d.schemaVersion=1; return d; }
    public static boolean servicesEnabled(Project p) {
        var s=get(p);
        return "ENABLED".equals(s.serviceMode) || ("AUTO".equals(s.serviceMode) && !FactorioModules.get(p).mods().isEmpty());
    }
    public static Data get(Project project) { return project.getService(FactorioSettings.class).getState(); }
    @Override public @NotNull Data getState() { return data; }
    @Override public void loadState(@NotNull Data state) { if(state.schemaVersion==0) { state.serviceMode=state.enabled?"ENABLED":"DISABLED"; state.schemaVersion=1; } state.libraryIgnoreDir=FactorioLibrary.removeObsoletePaths(state.libraryIgnoreDir); data = state; }
}
