package de.softwareforge.factorio;

import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.notification.*;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.progress.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFileManager;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

public final class FactorioActions {
    private static final String GROUP="Softwareforge Factorio";
    private static final String AUTOMATIC_LOG = "fde-automatic-setup.log";
    private static final int NOTIFICATION_LIMIT = 500;
    public static void report(Project project, String text, boolean error) {
        report(project, text, error, null);
    }

    static String notificationText(String text) {
        String summary = StringUtil.notNullize(text, "Unknown Factorio error");
        if (summary.length() > NOTIFICATION_LIMIT) summary = summary.substring(0, NOTIFICATION_LIMIT) + "…";
        return StringUtil.escapeXmlEntities(summary);
    }

    private static void report(Project project, String text, boolean error, Path log) {
        if (project.isDisposed()) return;
        var notification = NotificationGroupManager.getInstance().getNotificationGroup(GROUP)
            .createNotification(notificationText(text), error ? NotificationType.ERROR : NotificationType.INFORMATION);
        if (log != null) {
            boolean automatic = AUTOMATIC_LOG.equals(log.getFileName().toString());
            String label = automatic ? "Open latest log" : "Open log";
            notification.addAction(NotificationAction.createSimple(label, () -> {
                if (project.isDisposed()) return;
                var file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(log);
                // A retry overwrites the same file, so a cached editor may still show the previous failure.
                if (automatic && file != null) file.refresh(false, false);
                if (file != null && file.isValid()) new OpenFileDescriptor(project, file).navigate(true);
                else report(project, "This log is no longer available.", true);
            }));
        }
        notification.notify(project);
    }

    private static Path logDirectory(Project project) throws IOException {
        return Files.createDirectories(Definitions.cache(project).resolve("logs"));
    }

    static void reportAutomaticFailure(Project project, String message, Exception error) {
        Path log = null;
        String details = message;
        if (error instanceof Processes.CommandFailed failed && !failed.output.isEmpty()) details = failed.output;
        if (error.getCause() instanceof Processes.CommandFailed failed) details += "\n" + failed.output;
        try {
            // Automatic retries share one project log. Include every mod even when the balloon is truncated.
            log = Files.writeString(logDirectory(project).resolve(AUTOMATIC_LOG), details);
        } catch (IOException unavailable) {
            message += " Could not save the setup log.";
        }
        report(project, message, true, log);
    }
    public abstract static class ProjectAction extends AnAction {
        @Override public void update(AnActionEvent e) { e.getPresentation().setEnabled(e.getProject()!=null); }
        @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    }
    public static final class Setup extends ProjectAction {
        @Override public void actionPerformed(AnActionEvent e) {
            Project p=e.getProject(); if(p==null)return;
            ShowSettingsUtil.getInstance().showSettingsDialog(p,FactorioConfigurable.class);
        }
    }
    public static final class Generate extends ProjectAction {
        @Override public void actionPerformed(AnActionEvent e) {
            Project project = e.getProject();
            if (project == null) return;
            String problem = FactorioCompatibility.problem();
            if (problem != null) report(project, problem, true);
            else background(project, "Generate Factorio API", Toolkit.root(project),
                (indicator, log) -> Definitions.generate(project, indicator, log));
        }
    }
    public static final class Diagnose extends ProjectAction {
        @Override public void actionPerformed(AnActionEvent e) {
            Project project = e.getProject();
            if (project == null) return;
            background(project, "Check Factorio Toolchain", Toolkit.root(project), (indicator, output) -> {
                var results = new ToolchainCheck(project, indicator, output::detail).run();
                output.accept(ToolchainCheck.Result.HEADER);
                var failures = new ArrayList<String>();
                for (var result : results) {
                    output.detail(result.mark() + result.columns());
                    output.console.printCheck(result);
                    if (!result.passed() && !result.optional()) failures.add(result.name());
                }
                if (!failures.isEmpty()) throw new CheckFailed(String.join(", ", failures));
            });
        }
    }
    private static final class CheckFailed extends IOException {
        CheckFailed(String failures) { super(failures); }
    }
    public static final class Restart extends ProjectAction {
        @Override public void actionPerformed(AnActionEvent e) {
            Project p=e.getProject(); if(p==null)return;
            if(FactorioSettings.servicesEnabled(p)) FactorioServerManager.get(p).restart();
        }
    }
    public static final class ForgetPortalKey extends ProjectAction {
        @Override public void actionPerformed(AnActionEvent e) {
            Project project = e.getProject();
            if (project == null) return;
            int answer = Messages.showOkCancelDialog(project,
                "Forget the Mod Portal API key for all projects in this IDE? The next portal operation will ask for a key.",
                "Forget Mod Portal API Key", "Forget Key", "Cancel", Messages.getWarningIcon());
            if (answer != Messages.OK) return;
            ApplicationManager.getApplication().executeOnPooledThread(() -> {
                try {
                    PortalKey.forget(PasswordSafe.getInstance());
                    report(project, "Mod Portal API key removed from Password Safe.", false);
                } catch (ProcessCanceledException cancelled) {
                    throw cancelled;
                } catch (RuntimeException error) {
                    report(project, "Could not remove the Mod Portal API key. Check Password Safe.", true);
                }
            });
        }
    }
    private record Output(BufferedWriter writer, FactorioOutput console) implements Consumer<String> {
        void detail(String text) {
            try {
                synchronized (writer) { writer.write(text); writer.flush(); }
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }
        @Override public void accept(String text) {
            detail(text);
            console.print(text, com.intellij.execution.ui.ConsoleViewContentType.NORMAL_OUTPUT);
        }
    }
    private interface Job { void run(ProgressIndicator indicator, Output output) throws Exception; }
    private static void background(Project p,String title,Path directory,Job job) {
        var documents=FileDocumentManager.getInstance();
        for(var document:documents.getUnsavedDocuments()) {
            var file=documents.getFile(document);
            if(file!=null && (Path.of(file.getPath()).normalize().startsWith(directory) || (directory.equals(Toolkit.root(p)) && FactorioModules.get(p).containing(Path.of(file.getPath()))!=null))) documents.saveDocument(document);
        }
        var console = FactorioOutput.open(p,title);
        console.print("Directory: " + directory + "\n",com.intellij.execution.ui.ConsoleViewContentType.SYSTEM_OUTPUT);
        ProgressManager.getInstance().run(new Task.Backgroundable(p,title,true) {
            @Override public void run(ProgressIndicator indicator) {
                console.start(indicator);
                boolean acquired=false;
                Path path = null;
                try {
                    indicator.checkCanceled();
                    Processes.get(p).acquire(directory); acquired=true;
                    path = Files.createTempFile(logDirectory(p), "fde-", ".log");
                    console.print("Log: " + path + "\n",com.intellij.execution.ui.ConsoleViewContentType.SYSTEM_OUTPUT);
                    try(var writer=Files.newBufferedWriter(path)) {
                        job.run(indicator, new Output(writer, console));
                    }
                    console.finish(title+" completed.",false);
                    report(p,title+" completed.",false,path);
                } catch(com.intellij.openapi.progress.ProcessCanceledException cancelled) { console.finish(title+" cancelled. Review the working tree before retrying.",false); report(p,title+" cancelled. Review the log and working tree before retrying.",false); throw cancelled; }
                catch(Exception error) {
                    String message = title + " failed: " + error.getMessage();
                    console.finish(message, true);
                    boolean showLog = error instanceof CheckFailed || error instanceof Processes.CommandFailed
                        || error.getCause() instanceof Processes.CommandFailed || message.length() > NOTIFICATION_LIMIT;
                    report(p, message, true, showLog ? path : null);
                }
                finally { if(acquired)Processes.get(p).release(directory); VirtualFileManager.getInstance().asyncRefresh(null); }
            }
        });
    }
    public static class Command extends ProjectAction {
        private final String command;
        protected Command(String command) { this.command=command; }
        final List<String> initialArguments() { return List.of(command); }
        @Override public void actionPerformed(AnActionEvent e) {
            Project p=e.getProject(); if(p==null)return;
            final ModDiscovery.Mod selected;
            try { selected=Toolkit.selectMod(e); } catch(Exception ex) { report(p,ex.getMessage(),true); return; }
            if(selected==null)return;
            final Path mod=selected.root();
            List<String> args=new ArrayList<>(initialArguments());
            Map<String,String> env=new HashMap<>();
            String config=FactorioModules.get(p).packageConfig(selected);
            if(!config.isBlank())env.put("FMTK_CONFIG",config);
            if(command.equals("run")) { String script=Messages.showInputDialog(p,"Script name from info.json package.scripts","Run Package Script",null); if(script==null||script.isBlank())return; args.add(script); }
            if(command.equals("upload")) { String zip=Messages.showInputDialog(p,"Absolute path of ZIP to upload","Upload Mod ZIP",null); if(zip==null||zip.isBlank())return; args.add(zip); }
            background(p,"FDE "+command,mod,(indicator,log)->{
                var settings = FactorioSettings.get(p);
                try (var publishConfig = command.equals("publish")
                    ? PublishConfig.prepare(config, settings.publishAuthorName, settings.publishAuthorEmail, Definitions.cache(p).resolve("tmp"))
                    : new PublishConfig(config, false)) {
                    if (!publishConfig.path().isBlank()) env.put("FMTK_CONFIG", publishConfig.path());
                    var cli = Toolkit.command(p, args.toArray(String[]::new));
                    if(Set.of("publish","upload","details").contains(command)) {
                        var summary=ReleaseSummary.create(mod,args,publishConfig.path(),FactorioToolchain.forProject(p).commandPath);
                        KeyChoice choice = confirm(p, summary);
                        if (choice != KeyChoice.NONE) {
                            boolean saved = PortalKey.run(PasswordSafe.getInstance(), choice == KeyChoice.NEW, () -> promptKey(p), key -> {
                                env.put("FACTORIO_UPLOAD_API_KEY", key);
                                Processes.get(p).run(cli, mod, env, indicator, log);
                            });
                            if (!saved) report(p, "The portal command completed, but the new API key was not saved.", true);
                            return;
                        }
                    }
                    Processes.get(p).run(cli,mod,env,indicator,log);
                }
            });
        }

        enum KeyChoice { NONE, SAVED_OR_PROMPT, NEW }

        private static KeyChoice confirm(Project project, ReleaseSummary.Preview preview) {
            String accept = preview.acceptText();
            String[] buttons = switch (preview.keyPolicy()) {
                case REQUIRED -> new String[]{accept, accept + " with New Key…", "Cancel"};
                case OPTIONAL_FOR_HOOKS -> new String[]{accept, "Publish with Portal Key…", "Cancel"};
                case NONE -> new String[]{accept, "Cancel"};
            };
            int[] decision = {-1};
            ApplicationManager.getApplication().invokeAndWait(() -> decision[0] = Messages.showDialog(
                project, preview.message(), preview.title(), buttons, 0, Messages.getWarningIcon()));
            return keyChoice(preview.keyPolicy(), decision[0]);
        }

        static KeyChoice keyChoice(ReleaseSummary.KeyPolicy policy, int decision) {
            if (decision == 0) return policy == ReleaseSummary.KeyPolicy.REQUIRED ? KeyChoice.SAVED_OR_PROMPT : KeyChoice.NONE;
            if (decision == 1 && policy == ReleaseSummary.KeyPolicy.REQUIRED) return KeyChoice.NEW;
            if (decision == 1 && policy == ReleaseSummary.KeyPolicy.OPTIONAL_FOR_HOOKS) return KeyChoice.SAVED_OR_PROMPT;
            throw new ProcessCanceledException();
        }

        private static String promptKey(Project project) {
            String[] entered = {null};
            ApplicationManager.getApplication().invokeAndWait(() -> entered[0] = Messages.showPasswordDialog(project,
                "Mod Portal API key (saved for all projects after this command succeeds)", "Factorio Mod Portal", null));
            return entered[0];
        }
    }
    public static final class Package extends Command { public Package(){super("package");} }
    public static final class Version extends Command { public Version(){super("version");} }
    public static final class Datestamp extends Command { public Datestamp(){super("datestamp");} }
    public static final class Script extends Command { public Script(){super("run");} }
    public static final class Upload extends Command { public Upload(){super("upload");} }
    public static final class Details extends Command { public Details(){super("details");} }
    public static final class Publish extends Command { public Publish(){super("publish");} }
}
