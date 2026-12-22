package de.softwareforge.factorio;

import com.intellij.execution.RunManager;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.xdebugger.XDebuggerUtil;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public class FactorioBreakpointFilterTest extends HeavyPlatformTestCase {
    public void testOnlyEmmyLuaPlacementIsSuppressedInsideMods() throws Exception {
        var project = getProject();
        var settings = FactorioSettings.get(project);
        settings.serviceMode = "ENABLED";
        Path dir = Files.createTempDirectory(Files.createDirectories(Path.of(System.getProperty("factorio.test.work"))), "breakpoint-filter-");
        var mod = moduleFile(dir, "mod", FactorioWizard.MODULE_TYPE);
        var ordinary = moduleFile(dir, "ordinary", "EMPTY_MODULE");
        var runs = RunManager.getInstance(project);
        var config = runs.createConfiguration("Factorio", new FactorioDebug.Type().getConfigurationFactories()[0]);
        runs.addConfiguration(config);
        try {
            assertContainsElements(types(mod), "softwareforge-factorio-line", "dap-breakpoint");
            assertFalse(types(mod).contains("lua-line"));
            assertTrue(types(ordinary).contains("lua-line"));

            settings.serviceMode = "AUTO";
            assertTrue(types(mod).contains("lua-line"));
            settings.serviceMode = "DISABLED";
            assertTrue(types(mod).contains("lua-line"));
            assertFalse(types(mod).contains("softwareforge-factorio-line"));
        } finally {
            runs.removeConfiguration(config);
        }
    }

    public void testAutomaticDiscoveryInOrdinaryModule() throws Exception {
        checkDiscovery(false);
    }

    public void testAutomaticDiscoveryThroughSymlink() throws Exception {
        if (!com.intellij.openapi.util.SystemInfo.isWindows) checkDiscovery(true);
    }

    private void checkDiscovery(boolean linked) throws Exception {
        FactorioSettings.get(getProject()).serviceMode = "AUTO";
        Path dir = Files.createTempDirectory(Files.createDirectories(Path.of(System.getProperty("factorio.test.work"))), "breakpoint-auto-");
        if (linked) Files.createSymbolicLink(dir.resolve("imported"), Files.createDirectory(dir.resolve("source")));
        var mod = moduleFile(dir, "imported", "EMPTY_MODULE");
        var explicit = moduleFile(dir, "explicit", FactorioWizard.MODULE_TYPE);
        assertTrue(types(mod).contains("lua-line"));
        Files.writeString(dir.resolve("imported/info.json"), """
            {"name":"imported","version":"1.0.0","factorio_version":"2.1"}
            """);
        FactorioModules.get(getProject()).refresh();
        assertTrue(types(mod).contains("softwareforge-factorio-line"));
        assertFalse(types(mod).contains("lua-line"));
        // Discovery enables AUTO for the project, including explicit modules still being set up.
        assertTrue(types(explicit).contains("softwareforge-factorio-line"));
        assertFalse(types(explicit).contains("lua-line"));
        if (linked) {
            var source = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(dir.resolve("source/control.lua"));
            assertNotNull(source);
            assertFalse(types(source).contains("lua-line"));
        }
    }

    private VirtualFile moduleFile(Path dir, String name, String type) throws Exception {
        Path root = Files.createDirectories(dir.resolve(name));
        Path file = Files.writeString(root.resolve("control.lua"), "register(function(v) return v end)\n");
        var lua = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(file);
        assertNotNull(lua);
        WriteAction.run(() -> {
            var module = ModuleManager.getInstance(getProject()).newModule(dir.resolve(name + ".iml"), type);
            ModuleRootModificationUtil.addContentRoot(module, root.toString());
        });
        return lua;
    }

    private List<String> types(VirtualFile file) {
        return Arrays.stream(XDebuggerUtil.getInstance().getLineBreakpointTypes())
            .filter(type -> type.canPutAt(file, 0, getProject()))
            .map(type -> type.getId()).toList();
    }
}
