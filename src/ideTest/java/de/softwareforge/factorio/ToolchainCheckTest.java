package de.softwareforge.factorio;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.wm.RegisterToolWindowTask;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class ToolchainCheckTest extends HeavyPlatformTestCase {
    private FactorioToolchain.Catalog saved;
    private final FactorioToolchain.Catalog tools = new FactorioToolchain.Catalog();
    private Path bin;

    @Override protected void setUp() throws Exception {
        super.setUp();
        FactorioSettings.get(getProject()).serviceMode = "DISABLED";
        Files.createDirectories(Toolkit.root(getProject()));
        saved = FactorioToolchain.get().getState();
        bin = Files.createTempDirectory(Files.createDirectories(Path.of(System.getProperty("factorio.test.work"))), "check tools ");
        tools.commandPath = bin.toString();
        tools.cli = System.getProperty("factorio.test.toolkitCli");
        tools.installations.add(FactorioInstallation.create("Test", bin.resolve("factorio").toString()));
        FactorioToolchain.get().loadState(tools);
    }

    @Override protected void tearDown() throws Exception {
        try { FactorioToolchain.get().loadState(saved); }
        finally { super.tearDown(); }
    }

    private String executable(String name, String script) throws Exception {
        var file = Files.writeString(bin.resolve(name), "#!/bin/sh\n" + script + "\n");
        assertTrue(file.toFile().setExecutable(true));
        return file.toString();
    }

    public void testVersionsAndFeaturesAreIndependent() throws Exception {
        tools.node = executable("node", """
            if [ "$1" = --version ]; then echo v22.6.9
            elif [ "$2" = --version ]; then echo 2.2.0-14
            else exit 1; fi
            """);
        executable("factorio", """
            if [ "$1" = --help ]; then echo " --dap-other"
            else echo "Version: 2.1.28 (build 1234, mac-arm64, full)"; echo "Map input version: 0.18.0-0"; fi
            """);
        executable("git", "echo 'git version 2.51.0.windows.1'");
        executable("gpg", "echo 'gpg (GnuPG) 2.4.8'");
        var details = new StringBuilder();
        var results = new ToolchainCheck(getProject(), new EmptyProgressIndicator(), details::append).run();
        assertEquals(10, results.size());
        assertResult(results, "Lua breakpoint filter", "available", true);
        assertResult(results, "Node.js", "22.6.9", false);
        assertResult(results, "FMTK CLI", "2.2.0-14", false);
        assertResult(results, "Factorio", "2.1.28", true);
        assertResult(results, "Factorio debugger", "missing", false);
        assertResult(results, "Git (optional)", "2.51.0.windows.1", true);
        assertResult(results, "GPG (optional)", "2.4.8", true);
        assertTrue(details.toString().contains(bin.resolve("git").toString()));
        tools.node = executable("node", "echo v22.7.0");
        executable("factorio", "echo 'Version: 2.0.76 (build 1234)'");
        results = new ToolchainCheck(getProject(), new EmptyProgressIndicator(), text -> {}).run();
        assertResult(results, "Node.js", "22.7.0", true);
        assertResult(results, "Factorio", "2.0.76", false);
    }

    public void testCustomCliUsesMinimumVersionAndIgnoresBuildMetadata() throws Exception {
        executable("factorio", "echo 'Version: 2.1.28'");
        tools.node = executable("node", """
            if [ "$1" = --version ]; then echo v22.7.0
            elif [ "$2" = --version ]; then /bin/cat "$1"
            else exit 1; fi
            """);
        var cli = bin.resolve("custom.js");
        tools.cli = cli.toString();
        var check = new ToolchainCheck(getProject(), new EmptyProgressIndicator(), text -> {});
        for (String version : List.of("2.2.0-16", "2.2.0-16+local.1", "2.2.0-100", "2.2.0", "2.2.0+local", "2.3.0", "2.3.0-custom")) {
            Files.writeString(cli, version);
            var row = assertResult(check.run(), "FMTK CLI", version, true);
            assertEquals("2.2.0-16 or newer", row.expected());
        }
        for (String version : List.of("2.2.0-15", "2.2.0-9+local", "unknown")) {
            Files.writeString(cli, version);
            assertResult(check.run(), "FMTK CLI", version, false);
        }
    }

    public void testCommandFailuresDoNotHideLaterChecksOrSwallowCancellation() throws Exception {
        tools.node = bin.resolve("missing-node").toString();
        executable("factorio", "if [ \"$1\" = --help ]; then echo '  --dap  Start adapter'; else exit 3; fi");
        var indicator = new EmptyProgressIndicator();
        var check = new ToolchainCheck(getProject(), indicator, text -> {});
        var results = check.run();
        assertResult(results, "Node.js", "unavailable", false);
        assertResult(results, "FMTK CLI", "unavailable", false);
        assertResult(results, "Factorio", "unavailable", false);
        assertResult(results, "Factorio debugger", "--dap", true);
        indicator.cancel();
        try {
            check.run();
            fail("Cancelled probes must stop");
        } catch (ProcessCanceledException expected) {}
    }

    private static ToolchainCheck.Result assertResult(List<ToolchainCheck.Result> results, String name, String detected, boolean passed) {
        var row = results.stream().filter(result -> result.name().equals(name)).findFirst().orElseThrow();
        assertEquals(name, detected, row.detected());
        assertEquals(name, passed, row.passed());
        return row;
    }

    public void testActionPrintsOneRowPerCheckAndKeepsHelpInTheLog() throws Exception {
        tools.node = CommandEnvironment.findTool("node", "").orElseThrow().toString();
        executable("factorio", """
            if [ "$1" = --help ]; then echo "  --dap  Verbose adapter description"
            else echo "Version: 2.1.28 (build 1234, linux64, full)"; fi
            """);
        var windows = ToolWindowManager.getInstance(getProject());
        windows.registerToolWindow(RegisterToolWindowTask.closable("Factorio", FactorioIcons.TOOL_WINDOW));
        try {
            var action = ActionManager.getInstance().getAction("SoftwareforgeFactorio.Diagnose");
            var context = SimpleDataContext.getProjectContext(getProject());
            action.actionPerformed(AnActionEvent.createEvent(action, context, action.getTemplatePresentation().clone(),
                ActionPlaces.MAIN_MENU, ActionUiKind.NONE, null));
            String text = awaitReport();
            assertTrue(text, text.contains("Detected") && text.contains("Expected"));
            assertTrue(text, text.contains("Check Factorio Toolchain completed."));
            assertEquals(text, 8L, text.lines().filter(line -> line.startsWith("✓")).count());
            assertEquals(text, 2L, text.lines().filter(line -> line.startsWith("✗")).count());
            assertFalse(text, text.contains("Verbose adapter description"));
            String log = text.lines().filter(line -> line.startsWith("Log: ")).findFirst().orElseThrow();
            assertTrue(Files.readString(Path.of(log.substring(5))).contains("Verbose adapter description"));
        } finally {
            windows.unregisterToolWindow("Factorio");
        }
    }

    private String awaitReport() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            for (var editor : EditorFactory.getInstance().getAllEditors()) {
                String text = editor.getDocument().getText();
                if (text.startsWith("Check Factorio Toolchain\n") && (text.contains("completed.") || text.contains("failed:"))) return text;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Missing toolchain report");
    }
}
