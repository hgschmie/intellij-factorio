package de.softwareforge.factorio;

import com.intellij.openapi.module.ModuleType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import com.tang.intellij.lua.debugger.LuaLineBreakpointFilter;
import java.nio.file.Path;

/** Leaves breakpoint placement in mod sources to the Factorio debugger. */
public final class FactorioBreakpointFilter implements LuaLineBreakpointFilter {
    @Override public boolean suppressesLineBreakpoints(Project project, VirtualFile file) {
        if (project.isDisposed() || !file.isInLocalFileSystem()
                || !FactorioDebug.Breakpoint.accepts(project, file)) return false;

        // Explicit mod modules are known before discovery has read their info.json.
        var module = ProjectFileIndex.getInstance(project).getModuleForFile(file);
        if (module != null && FactorioWizard.MODULE_TYPE.equals(ModuleType.get(module).getId())) return true;

        // ModDiscovery stores real paths. Match linked files against those roots using the VFS.
        String canonical = file.getCanonicalPath();
        if (canonical == null) return false;
        Path path = Path.of(canonical);
        return FactorioModules.get(project).mods().stream().anyMatch(mod -> path.startsWith(mod.root()));
    }
}
