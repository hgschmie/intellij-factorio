package de.softwareforge.factorio;

import com.intellij.ide.plugins.PluginDetailsService;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.project.Project;
import com.intellij.util.text.VersionComparatorUtil;
import java.util.ArrayList;
import org.jetbrains.annotations.Nullable;

/** Checks installed companions before FDE claims Lua files or launches a debugger. */
final class FactorioCompatibility {
    static final String EMMY_MIN = "0.30.0-228";
    static final String LSP_MIN = "0.31.0";
    private static final String RESTART = " Open Settings → Plugins and restart the IDE after updating.";

    private FactorioCompatibility() {}

    // Both plugin dependencies are fixed for the lifetime of FDE's class loader.
    static final class Installed {
        static final String emmy = display(version("com.cppcxy.Intellij-EmmyLua"));
        static final String lsp = display(version("com.redhat.devtools.lsp4ij"));
        static final boolean routing = hasRouting(FactorioCompatibility.class.getClassLoader());
        static final Problems problems = check(emmy, lsp, routing);
    }

    private static @Nullable String version(String id) {
        var plugin = PluginDetailsService.getInstance().findDetails(PluginId.getId(id));
        return plugin == null ? null : plugin.getVersion();
    }

    static @Nullable String problem() {
        return Installed.problems.services();
    }

    static @Nullable String debugProblem() {
        return Installed.problems.debugger();
    }

    record Problems(@Nullable String services, @Nullable String debugger) {}

    static Problems check(String emmy, String lsp, ClassLoader loader) {
        return check(emmy, lsp, hasRouting(loader));
    }

    private static Problems check(String emmy, String lsp, boolean routing) {
        var problems = new ArrayList<String>();
        if (!atLeast(emmy, EMMY_MIN) || !routing) {
            problems.add("Install the FDE companion EmmyLua2 " + EMMY_MIN
                + " or later with mod routing support (installed: " + display(emmy) + ").");
        }
        // Factorio speaks DAP directly through LSP4IJ. Only language services need EmmyLua2 routing.
        String debugger = null;
        if (!atLeast(lsp, LSP_MIN)) {
            String update = "Update LSP4IJ to " + LSP_MIN + " or later (installed: " + display(lsp) + ").";
            problems.add(update);
            debugger = "Factorio debugging is unavailable. " + update + RESTART;
        }
        if (problems.isEmpty()) return new Problems(null, null);
        String affected = debugger == null ? "Factorio language services" : "Factorio language services and debugging";
        return new Problems(affected + " are unavailable. " + String.join(" ", problems) + RESTART, debugger);
    }

    private static String display(String version) {
        return version == null || version.isBlank() ? "unknown" : version;
    }

    static boolean atLeast(String version, String minimum) {
        return version != null && version.matches("[0-9]+\\.[0-9]+\\.[0-9]+([.-].+)?")
            && VersionComparatorUtil.compare(version, minimum) >= 0;
    }

    // Breakpoint filtering is independent of Lua services and DAP.
    static boolean hasBreakpointFilter(ClassLoader loader) {
        try {
            Class.forName("com.tang.intellij.lua.debugger.LuaLineBreakpointFilter", false, loader);
            return true;
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return false;
        }
    }

    // A newer upstream EmmyLua2 can share the plugin ID without the companion's hooks.
    private static boolean hasRouting(ClassLoader loader) {
        try {
            Class.forName("com.cppcxy.ide.lsp.EmmyLuaServerProvider", false, loader);
            Class.forName("com.tang.intellij.lua.lang.LuaLanguageLevelProvider", false, loader);
            var method = Class.forName("com.cppcxy.ide.lsp.EmmyLuaServerRouting", false, loader)
                .getMethod("ownershipChanged", Project.class);
            return java.lang.reflect.Modifier.isStatic(method.getModifiers()) && method.getReturnType() == void.class;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return false;
        }
    }
}
