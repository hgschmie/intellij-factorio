package de.softwareforge.factorio;

import com.intellij.notification.Notification;
import com.intellij.notification.Notifications;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.execution.ui.ConsoleViewContentType;
import java.nio.file.Files;
import java.nio.file.Path;

public class FactorioOutputTest extends HeavyPlatformTestCase {
    public void testAutomaticFailureProvidesALogWithoutPuttingOutputInTheNotification() throws Exception {
        var project = getProject();
        FactorioSettings.get(project).serviceMode = "DISABLED";
        assertTrue(ActionManager.getInstance().getAction("SoftwareforgeFactorio.ForgetPortalKey")
            instanceof FactorioActions.ForgetPortalKey);
        var notifications = new java.util.ArrayList<Notification>();
        project.getMessageBus().connect(getTestRootDisposable()).subscribe(Notifications.TOPIC, new Notifications() {
            @Override public void notify(Notification notification) {
                if ("Softwareforge Factorio".equals(notification.getGroupId())) notifications.add(notification);
            }
        });
        String output = "API generation failed\n<details>&[redacted]\n";
        var error = new Processes.CommandFailed(7, output);
        FactorioActions.reportAutomaticFailure(project, "Cannot configure <mod>: " + error.getMessage(), error);
        assertEquals(1, notifications.size());
        var notification = notifications.getFirst();
        try {
            assertEquals("Cannot configure &lt;mod&gt;: Command failed (exit 7).", notification.getContent());
            assertEquals("Open latest log", notification.getActions().getFirst().getTemplatePresentation().getText());
            var logs = Definitions.cache(project).resolve("logs");
            VfsRootAccess.allowRootAccess(getTestRootDisposable(), logs.toString());
            var automatic = logs.resolve("fde-automatic-setup.log");
            assertEquals(output, Files.readString(automatic));
            var file = openLog(notification, output);
            var manual = Files.createTempFile(logs, "fde-", ".log");
            Files.writeString(manual, "manual action");
            long count = logCount(logs);
            FactorioActions.reportAutomaticFailure(project, "Retry failed", new Processes.CommandFailed(8, "retry"));
            assertEquals(count, logCount(logs));
            assertEquals("retry", Files.readString(automatic));
            assertEquals("manual action", Files.readString(manual));
            assertEquals(file, openLog(notifications.getLast(), "retry"));
            FileEditorManager.getInstance(project).closeFile(file);
            FactorioActions.reportAutomaticFailure(project, "Another failure", new Processes.CommandFailed(9, "third error"));
            assertEquals(file, openLog(notification, "third error"));
            FactorioProfiling.error(project, "Bad profile <mod> & file");
            assertEquals("Bad profile &lt;mod&gt; &amp; file", notifications.getLast().getContent());
        } finally {
            notifications.forEach(Notification::expire);
        }
    }

    private VirtualFile openLog(Notification notification, String expected) {
        Notification.fire(notification, notification.getActions().getFirst(), null);
        var editors = FileEditorManager.getInstance(getProject());
        var editor = editors.getSelectedTextEditor();
        assertNotNull(editor);
        assertEquals(expected, editor.getDocument().getText());
        return editors.getSelectedFiles()[0];
    }

    private static long logCount(Path directory) throws java.io.IOException {
        try (var logs = Files.list(directory)) {
            return logs.count();
        }
    }

    public void testConsoleLifecycleAndCancellation() {
        FactorioSettings.get(getProject()).serviceMode = "DISABLED";
        // Platform tests do not initialize declarative tool windows automatically.
        ToolWindowManager.getInstance(getProject()).registerToolWindow(
            com.intellij.openapi.wm.RegisterToolWindowTask.closable("Factorio", FactorioIcons.TOOL_WINDOW));
        var output = FactorioOutput.open(getProject(), "Test execution");
        var indicator = new EmptyProgressIndicator();
        output.start(indicator);
        output.print("Visible execution output\n", ConsoleViewContentType.NORMAL_OUTPUT);
        var manager = ToolWindowManager.getInstance(getProject()).getToolWindow("Factorio").getContentManager();
        var content = manager.getSelectedContent();
        assertNotNull(content);
        assertEquals("Test execution", content.getDisplayName());
        manager.removeContent(content, true);
        assertTrue(indicator.isCanceled());
        output.finish("Cancelled", false);
        ToolWindowManager.getInstance(getProject()).unregisterToolWindow("Factorio");
    }
}
