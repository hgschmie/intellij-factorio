package de.softwareforge.factorio;

import com.intellij.testFramework.HeavyPlatformTestCase;

public class FactorioCompatibilityTest extends HeavyPlatformTestCase {
    private final ClassLoader loader = FactorioCompatibility.class.getClassLoader();

    public void testInstalledPluginsAndLaterCompatibleBuilds() {
        assertNull(FactorioCompatibility.problem());
        assertNull(FactorioCompatibility.debugProblem());
        assertNull(FactorioCompatibility.check("0.30.0-228", "0.31.0", loader).services());
        assertNull(FactorioCompatibility.check("0.30.0-1000", "0.31.10", loader).services());
        assertNull(FactorioCompatibility.check("0.31.0", "0.32.0", loader).services());
    }

    public void testOldOrUnknownVersionsExplainHowToRecover() {
        var problems = FactorioCompatibility.check("0.30.0-227", "0.30.3", loader);
        String both = problems.services();
        for (String text : new String[]{"0.30.0-227", "0.30.0-228", "0.30.3", "0.31.0", "Settings", "restart"}) {
            assertTrue(both, both.contains(text));
        }
        assertTrue(problems.debugger(), problems.debugger().contains("LSP4IJ to 0.31.0"));
        assertFalse(problems.debugger().contains("EmmyLua2"));
        var oldEmmy = FactorioCompatibility.check("0.30.0", "0.31.0", loader);
        assertTrue(oldEmmy.services().contains("EmmyLua2"));
        assertFalse(oldEmmy.services().contains("debugging"));
        assertNull(oldEmmy.debugger());
        assertTrue(FactorioCompatibility.check("0.30.0-228", "0.31.0-SNAPSHOT", loader).debugger().contains("LSP4IJ"));
        assertTrue(FactorioCompatibility.check(null, "unknown", loader).services().contains("unknown"));
    }

    public void testMissingBreakpointFilterPreservesServicesAndDebugging() {
        var older = without("com.tang.intellij.lua.debugger.LuaLineBreakpointFilter");
        assertFalse(FactorioCompatibility.hasBreakpointFilter(older));
        var problems = FactorioCompatibility.check("0.30.0-228", "0.31.0", older);
        assertNull(problems.services());
        assertNull(problems.debugger());
    }

    private ClassLoader without(String missingClass) {
        return new ClassLoader(loader) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals(missingClass)) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
    }

    public void testNewerEmmyLuaWithoutRoutingIsIncompatible() {
        var unpatched = without("com.cppcxy.ide.lsp.EmmyLuaServerRouting");
        var problems = FactorioCompatibility.check("0.31.0", "0.31.0", unpatched);
        assertNull(problems.debugger());
        String problem = problems.services();
        assertTrue(problem, problem.contains("mod routing") && problem.contains("0.31.0"));
        assertFalse(problem, problem.contains("LSP4IJ"));
    }
}
