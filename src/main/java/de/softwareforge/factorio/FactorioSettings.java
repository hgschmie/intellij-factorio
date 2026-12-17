package de.softwareforge.factorio;

import com.intellij.openapi.components.*;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

@Service(Service.Level.PROJECT)
@State(name = "FactorioToolkit", storages = @Storage(StoragePathMacros.WORKSPACE_FILE))
public final class FactorioSettings implements PersistentStateComponent<FactorioSettings.Data> {
    public static class Data extends FactorioToolchain.Paths {
        public boolean enabled; // Legacy serialized setting.
        public String serviceMode = "AUTO";
        public int schemaVersion = 0;
        public String publishAuthorName = "";
        public String publishAuthorEmail = "";
        public boolean hideDebugAddresses;
        public String lastProfileDirectory = "";
        public String activeMod = "";
        public String dependencies = "";
        public String libraryIgnoreDir = FactorioLibrary.IGNORE_DIR;
        public String libraryIgnoreGlobs = FactorioLibrary.IGNORE_GLOBS;
        public String packageConfig = "";
    }
    private Data data = fresh();
    private static Data fresh() { var d=new Data(); d.schemaVersion=1; return d; }
    public static boolean servicesEnabled(Project p) {
        if (FactorioCompatibility.problem() != null) return false;
        var s=get(p);
        return "ENABLED".equals(s.serviceMode) || ("AUTO".equals(s.serviceMode) && !FactorioModules.get(p).mods().isEmpty());
    }
    public static Data get(Project project) { return project.getService(FactorioSettings.class).getState(); }
    @Override public @NotNull Data getState() { return data; }
    @Override public void loadState(@NotNull Data state) { if(state.schemaVersion==0) { state.serviceMode=state.enabled?"ENABLED":"DISABLED"; state.schemaVersion=1; } state.libraryIgnoreDir=FactorioLibrary.removeObsoletePaths(state.libraryIgnoreDir); data = state; }
}
