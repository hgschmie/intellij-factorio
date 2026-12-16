package de.softwareforge.factorio;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.LangDataKeys;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import java.io.IOException;
import java.util.List;

/** Changes the selected module's entry in its effective installation's mods folder. */
public abstract class ModLinkAction extends DumbAwareAction {
    private final boolean link;

    private ModLinkAction(boolean link) {
        this.link = link;
    }

    /** Keeps the section dividers out of menus that have no mod selection. */
    public static final class Group extends DefaultActionGroup implements DumbAware {
        @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

        @Override public void update(AnActionEvent event) {
            event.getPresentation().setEnabledAndVisible(selected(event) != null);
        }
    }

    public static final class Link extends ModLinkAction {
        public Link() { super(true); }
    }

    public static final class Unlink extends ModLinkAction {
        public Unlink() { super(false); }
    }

    static boolean supported() {
        return SystemInfo.isMac || SystemInfo.isLinux;
    }

    private static ModLocation selected(AnActionEvent event) {
        var project = event.getProject();
        if (!supported() || project == null) return null;
        var files = event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        var modules = event.getData(LangDataKeys.MODULE_CONTEXT_ARRAY);
        if ((files != null && files.length > 1) || (modules != null && modules.length > 1)) return null;
        var file = event.getData(CommonDataKeys.VIRTUAL_FILE);
        if (file == null && files != null && files.length == 1) file = files[0];
        var registry = FactorioModules.get(project);
        if (file != null) return registry.location(null, file);
        var module = event.getData(LangDataKeys.MODULE_CONTEXT);
        if (module == null && modules != null && modules.length == 1) module = modules[0];
        return registry.location(module, null);
    }

    @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override public void update(AnActionEvent event) {
        var location = selected(event);
        if (location == null) {
            event.getPresentation().setEnabledAndVisible(false);
            return;
        }
        // The game folder can be outside IntelliJ's watched project roots.
        var current = ModLocation.inspect(location.mod(), location.entry().getParent());
        if (current.state() != location.state()) FactorioModules.get(event.getProject()).schedule();
        var required = link ? ModLocation.State.EXTERNAL : ModLocation.State.LINKED;
        event.getPresentation().setVisible(true);
        event.getPresentation().setEnabled(current.state() == required);
        event.getPresentation().setDescription((link ? "Create " : "Remove ") + location.entry());
    }

    @Override public void actionPerformed(AnActionEvent event) {
        var project = event.getProject();
        var location = selected(event);
        if (project == null || location == null) return;
        var registry = FactorioModules.get(project);
        ProgressManager.getInstance().run(new Task.Backgroundable(project, link ? "Link mod" : "Unlink mod", false) {
            @Override public void run(ProgressIndicator indicator) {
                try {
                    var paths = ReadAction.computeBlocking(() -> {
                        var module = registry.module(location.mod());
                        return module == null ? null : FactorioToolchain.forModule(project, module);
                    });
                    if (paths == null || !paths.modsDirectory().equals(location.entry().getParent())) {
                        throw new IOException("The selected Factorio installation changed. Try again.");
                    }
                    location.setLinked(link);
                    LocalFileSystem.getInstance().refreshNioFiles(List.of(location.entry().getParent()), true, false, null);
                    String message = link ? "Linked " + location.mod().name() + " at " : "Removed mod link at ";
                    FactorioActions.report(project, message + StringUtil.escapeXmlEntities(location.entry().toString()), false);
                } catch (ProcessCanceledException cancelled) {
                    throw cancelled;
                } catch (IOException | RuntimeException error) {
                    String message = link ? "Could not link " : "Could not unlink ";
                    FactorioActions.report(project, message + location.mod().name() + ". " +
                        StringUtil.escapeXmlEntities(StringUtil.notNullize(error.getMessage(), "Check the mod and Factorio home.")), true);
                } finally {
                    registry.schedule();
                }
            }
        });
    }
}
