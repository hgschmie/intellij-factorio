package de.softwareforge.factorio;

import com.google.gson.JsonParseException;
import com.intellij.execution.configurations.*;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.runners.ExecutionEnvironmentBuilder;
import com.intellij.execution.ExecutionManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.components.BaseState;
import com.intellij.openapi.components.StoredProperty;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.fileTypes.*;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SettingsEditor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.NotNullLazyValue;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.xdebugger.*;
import com.intellij.xdebugger.breakpoints.*;
import com.intellij.xdebugger.evaluation.XDebuggerEditorsProvider;
import com.redhat.devtools.lsp4ij.dap.*;
import com.redhat.devtools.lsp4ij.dap.breakpoints.*;
import com.redhat.devtools.lsp4ij.dap.configurations.*;
import com.redhat.devtools.lsp4ij.dap.descriptors.*;
import com.redhat.devtools.lsp4ij.settings.ServerTrace;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;


public final class FactorioDebug {
    public static final String ID = "softwareforge.factorio.debug";
    private static final String DEFAULT_LAUNCH = "{\"request\":\"launch\",\"factorioArgs\":[],\"followSymlinks\":true,\"hookDebugConsole\":false}";
    private static final String INVALID_LAUNCH = "Invalid Factorio launch settings. Check the JSON and the factorioArgs string array.";
    static GeneralCommandLine adapterCommand(String executable, String workingDirectory) {
        return new GeneralCommandLine(executable, "--dap")
            .withEnvironment(FactorioInstallation.GAME_ENVIRONMENT)
            .withWorkDirectory(workingDirectory)
            .withCharset(java.nio.charset.StandardCharsets.UTF_8);
    }

    static FactorioToolchain.Paths launchPaths(DAPRunConfigurationOptions options, Project project, String moduleName) {
        var module = com.intellij.openapi.module.ModuleManager.getInstance(project).findModuleByName(moduleName);
        var paths = FactorioToolchain.forModule(project, module);
        if (options instanceof Options own) {
            var catalog = FactorioToolchain.get().settings(project);
            var selected = catalog.find(own.getInstallationId());
            if (selected != null) paths = catalog.resolve(selected);
        }
        // LSP4IJ 0.31 marks the newer command getters internal. Keep explicit executable overrides.
        String command = options.getCommand();
        if (command != null && !command.isBlank()) {
            paths = new FactorioToolchain.Paths();
            paths.factorio = command;
        }
        return paths;
    }

    static void applyHome(Map<String, Object> launch, FactorioToolchain.Paths installation) {
        var args = (List<?>)launch.getOrDefault("factorioArgs", List.of());
        // A user-selected profile controls write-data and mods unless the run also specifies --mod-directory.
        if (hasArgument(args, "--config") || hasArgument(args, "-c")) return;
        var resolved = new ArrayList<Object>(args);
        if (!hasArgument(args, "--mod-directory")) {
            resolved.add("--mod-directory");
            resolved.add(installation.modsDirectory().toString());
        }
        if (!installation.home.isBlank()) {
            Path config = installation.homeDirectory().resolve("config/config.ini");
            if (Files.isRegularFile(config)) {
                resolved.add("--config");
                resolved.add(config.toString());
            }
        }
        launch.put("factorioArgs", resolved);
    }

    private static boolean hasArgument(List<?> args, String option) {
        return args.stream().map(String::valueOf).anyMatch(a -> a.equals(option) || a.startsWith(option + "="));
    }

    public static final class Type extends ConfigurationTypeBase {
        public Type() { super("SoftwareforgeFactorio", "Factorio", "Run and debug a Factorio mod", NotNullLazyValue.createValue(() -> FactorioIcons.FACTORIO)); addFactory(new Factory(this)); }
    }
    public static final class Factory extends ConfigurationFactory {
        public Factory(ConfigurationType type) { super(type); }
        @Override public String getId() { return "Factorio"; }
        @Override public RunConfiguration createTemplateConfiguration(Project project) { return new Configuration(project,this,"Factorio"); }
        @Override public Class<? extends BaseState> getOptionsClass() { return Options.class; }
    }
    public static final class Options extends DAPRunConfigurationOptions {
        private final StoredProperty<String> installationId = string("").provideDelegate(this,"installationId");
        public String getInstallationId() { return Objects.toString(installationId.getValue(this),""); }
        public void setInstallationId(String value) { installationId.setValue(this,value); }
        private final StoredProperty<Boolean> dapLogToFile = property(false).provideDelegate(this,"dapLogToFile");
        private final StoredProperty<String> dapLogDirectory = string("").provideDelegate(this,"dapLogDirectory");
        public boolean getDapLogToFile() { return dapLogToFile.getValue(this); }
        public void setDapLogToFile(boolean value) { dapLogToFile.setValue(this,value); }
        public String getDapLogDirectory() { return Objects.toString(dapLogDirectory.getValue(this),""); }
        public void setDapLogDirectory(String value) { dapLogDirectory.setValue(this,value); }
        static Path defaultLogDirectory() { return Path.of(PathManager.getLogPath(),"factorio","dap"); }
        Path logDirectory() {
            if(getDapLogDirectory().isBlank()) return defaultLogDirectory();
            Path directory=Path.of(getDapLogDirectory());
            if(directory.isAbsolute()) return directory;
            return Path.of(Objects.toString(getWorkingDirectory(),".")).resolve(directory).toAbsolutePath().normalize();
        }
    }
    public static final class Configuration extends DAPRunConfiguration {
        @Override public Options getOptions() { return (Options)super.getOptions(); }
        private String modModule="";
        @Override public void writeExternal(org.jdom.Element e){ super.writeExternal(e);e.setAttribute("factorioModule",modModule); }
        @Override public void readExternal(org.jdom.Element e) throws com.intellij.openapi.util.InvalidDataException { super.readExternal(e);modModule=e.getAttributeValue("factorioModule",""); }
        public Configuration(Project project, ConfigurationFactory factory, String name) {
            super(project,factory,name); setServerId(ID); setServerName("Factorio");
            setWorkingDirectory(project.getBasePath());
            var detected=FactorioModules.get(project).mods();
            if(detected.size()==1){modModule=detected.getFirst().module();setWorkingDirectory(detected.getFirst().root().toString());}
            setDebugMode(DebugMode.LAUNCH);
            // IntelliJ creates templates even when the installed LSP4IJ predates the DAP parameter API.
            if (FactorioCompatibility.debugProblem() == null) setDapParameters(DEFAULT_LAUNCH);
        }
        @Override public SettingsEditor<? extends RunConfiguration> getConfigurationEditor() { return new Editor(getProject()); }
        @Override public RunProfileState getState(com.intellij.execution.Executor executor, ExecutionEnvironment environment) {
            var state = (DAPCommandLineState) super.getState(executor, environment);
            state.setConsoleBuilder(new com.redhat.devtools.lsp4ij.dap.console.DAPTextConsoleBuilderImpl(getProject()) {
                @Override protected com.intellij.execution.ui.ConsoleView createConsole() {
                    return new FactorioDebugConsole(getProject());
                }
            });
            return state;
        }
        @Override public void checkConfiguration() throws RuntimeConfigurationException {
            String problem = FactorioCompatibility.debugProblem();
            if (problem != null) throw new RuntimeConfigurationError(problem);
            if (!modModule.isBlank() && FactorioModules.get(getProject()).mods().stream().noneMatch(m->m.module().equals(modModule))) throw new RuntimeConfigurationError("Factorio module is missing or invalid: " + modModule);
            if (!Files.isExecutable(Path.of(launchPaths(getOptions(), getProject(), modModule).factorio))) throw new RuntimeConfigurationError("Select an executable Factorio installation");
            try { new FactorioLaunch(getDapParameters()); }
            catch (JsonParseException e) { throw new RuntimeConfigurationError(INVALID_LAUNCH); }
        }
    }
    public static final class Editor extends SettingsEditor<DAPRunConfiguration> {
        private final JComponent panel;
        private final com.intellij.openapi.ui.ComboBox<FactorioInstallation> installation = new com.intellij.openapi.ui.ComboBox<>();
        private FactorioInstallation legacy;
        private final TextFieldWithBrowseButton cwd,save,mods,config,logDirectory;
        private final JCheckBox trace=new com.intellij.ui.components.JBCheckBox("Enable DAP logging");
        private final JCheckBox logToFile=new com.intellij.ui.components.JBCheckBox("Save DAP log to file");
        private final com.intellij.ui.components.JBTextArea extra = new com.intellij.ui.components.JBTextArea(3,36);
        private final JLabel launchError = new com.intellij.ui.components.JBLabel(INVALID_LAUNCH);
        private FactorioLaunch launch;
        private final com.intellij.openapi.ui.ComboBox<String> module=new com.intellij.openapi.ui.ComboBox<>();
        private final Project project;
        public Editor(Project project) {
            this.project=project;
            cwd=FactorioForms.path(project,"Select Working Directory",true,"");
            save=FactorioForms.path(project,"Select Save ZIP",false,"Optional");
            mods=FactorioForms.path(project,"Select Mod Directory",true,"Use Config file if selected, otherwise Factorio home");
            mods.getTextField().setToolTipText("An explicit folder overrides the mods folder from config.ini or the selected installation.");
            config=FactorioForms.path(project,"Select Factorio Configuration",false,"Optional config.ini");
            logDirectory=FactorioForms.path(project,"Select DAP Log Output Folder",true,Options.defaultLogDirectory().toString());
            trace.setToolTipText("Verbose protocol messages in the debug console, or only in a file when saving is enabled. Applies to the next session.");
            logToFile.setToolTipText("Save full DAP messages as JSON Lines in a new file for each session; normal console output remains visible.");
            logDirectory.setToolTipText("Leave blank for "+Options.defaultLogDirectory()+". Relative paths use the working directory.");
            trace.addActionListener(e -> updateLoggingControls());
            logToFile.addActionListener(e -> updateLoggingControls());
            module.addItem("");FactorioModules.get(project).mods().forEach(m->module.addItem(m.module()));
            module.addActionListener(e->FactorioModules.get(project).mods().stream().filter(m->m.module().equals(module.getSelectedItem())).findFirst().ifPresent(m->cwd.setText(m.root().toString())));
            var form=new FactorioForms.Form();
            form.row("Mod module",FactorioForms.left(module));form.row("Factorio installation", installation);
            form.row("Working directory",cwd);form.row("Save ZIP",save);form.row("Mod directory",mods);form.row("Config file",config);
            extra.setToolTipText("One argument per line");
            form.row("Additional arguments",new com.intellij.ui.components.JBScrollPane(extra));
            launchError.setVisible(false);
            form.full(launchError);
            form.section("DAP logging");
            form.full(trace);form.full(logToFile);form.row("Output folder",logDirectory);
            updateLoggingControls();
            panel=form.topAligned();
        }
        private void updateLoggingControls() {
            logToFile.setEnabled(trace.isSelected());
            logDirectory.setEnabled(trace.isSelected() && logToFile.isSelected());
        }
        @Override protected JComponent createEditor() { return panel; }
        @Override protected void resetEditorFrom(DAPRunConfiguration c) {
            String problem = FactorioCompatibility.debugProblem();
            if (problem != null) {
                launchError.setText(problem);
                launchError.setVisible(true);
                return;
            }
            trace.setSelected(c.getServerTrace()!=ServerTrace.off);
            if(c instanceof Configuration own) {
                logToFile.setSelected(own.getOptions().getDapLogToFile());
                logDirectory.setText(own.getOptions().getDapLogDirectory());
            }
            updateLoggingControls();
            if(c instanceof Configuration own){ if(!own.modModule.isBlank() && java.util.stream.IntStream.range(0,module.getItemCount()).noneMatch(i->module.getItemAt(i).equals(own.modModule))) module.addItem(own.modModule); module.setSelectedItem(own.modModule); }
            installation.removeAllItems();
            var inherit = new FactorioInstallation();
            inherit.name = "Use module or project installation";
            installation.addItem(inherit);
            var catalog = FactorioToolchain.get().settings(project);
            catalog.installations.forEach(installation::addItem);
            if (c instanceof Configuration own && catalog.find(own.getOptions().getInstallationId()) != null)
                installation.setSelectedItem(catalog.find(own.getOptions().getInstallationId()));
            legacy = null;
            String command = c.getCommand();
            if (command != null && !command.isBlank()) {
                legacy = FactorioInstallation.create(command, command);
                installation.addItem(legacy);
                installation.setSelectedItem(legacy);
            }
            cwd.setText(c.getWorkingDirectory());
            // A generic DAP configuration can still have Attach selected while switching adapters.
            // Read its Launch settings without changing the stored mode until Apply.
            if (c.getDebugMode() == DebugMode.ATTACH) {
                c = (DAPRunConfiguration) c.clone();
                c.setDebugMode(DebugMode.LAUNCH);
            }
            String source = c.getDapParameters();
            // The generic LSP4IJ template starts empty. FDE's own template already has launch settings.
            if (!(c instanceof Configuration) && (source == null || source.isBlank())) source = DEFAULT_LAUNCH;
            try {
                launch = new FactorioLaunch(source);
            } catch (JsonParseException e) {
                launch = null;
            }
            launchError.setVisible(launch == null);
            save.setText(launch == null ? "" : launch.path("--load-game"));
            mods.setText(launch == null ? "" : launch.path("--mod-directory"));
            config.setText(launch == null ? "" : launch.path("--config"));
            extra.setText(launch == null ? "" : launch.additionalArguments());
        }
        @Override protected void applyEditorTo(DAPRunConfiguration c) throws ConfigurationException {
            if (launch == null) throw new ConfigurationException(launchError.getText());
            String updated = launch.withArguments(Map.of("--load-game", save.getText(),
                "--mod-directory", mods.getText(), "--config", config.getText()), extra.getText());
            c.setServerTrace(trace.isSelected()?ServerTrace.verbose:ServerTrace.off);
            if(c instanceof Configuration own) {
                own.getOptions().setDapLogToFile(logToFile.isSelected());
                own.getOptions().setDapLogDirectory(logDirectory.getText().trim());
            }
            var selected = (FactorioInstallation)installation.getSelectedItem();
            if (c instanceof Configuration own) {
                own.modModule = Objects.toString(module.getSelectedItem(), "");
                own.getOptions().setInstallationId(selected == legacy ? "" : FactorioToolchainFields.selection(installation));
                c.setCommand(selected != null && selected == legacy ? selected.factorio : "");
            } else c.setCommand(selected == null ? "" : selected.factorio);
            c.setServerId(ID);
            c.setWorkingDirectory(cwd.getText().trim()); c.setDebugMode(DebugMode.LAUNCH);
            c.setDapParameters(updated);
        }
    }
    public static final class DescriptorFactory extends DebugAdapterDescriptorFactory {
        @Override public List<LaunchConfiguration> getLaunchConfigurations() {
            return List.of(new LaunchConfiguration(ID, "Factorio", DEFAULT_LAUNCH, DebugMode.LAUNCH));
        }

        @Override public boolean canRun(String executorId) {
            // The generic DAP factory accepts every executor, including JVM profilers.
            // Factorio supports its native Lua recorder, Run and Debug only.
            return com.intellij.execution.executors.DefaultRunExecutor.EXECUTOR_ID.equals(executorId)
                    || com.intellij.execution.executors.DefaultDebugExecutor.EXECUTOR_ID.equals(executorId)
                    || FactorioProfiling.EXECUTOR_ID.equals(executorId);
        }
        @Override public DebugAdapterDescriptor createDebugAdapterDescriptor(RunConfigurationOptions options, ExecutionEnvironment environment) { return new Descriptor((DAPRunConfigurationOptions)options,environment,this); }
        @Override public SettingsEditor<? extends RunConfiguration> getConfigurationEditor(Project project) { return new Editor(project); }
        @Override public boolean supportsBreakpointType(XBreakpointType type) { return type instanceof Breakpoint; }
        @Override public boolean isDebuggableFile(VirtualFile file, Project project) { return FactorioSettings.servicesEnabled(project) && "lua".equals(file.getExtension()); }
    }
    public static final class Descriptor extends DebugAdapterDescriptor {
        private static final Key<Object> RESTART_DATA = Key.create("factorio.dap.restartData");
        private final DAPRunConfigurationOptions settings;
        private final FactorioDebugVariables variables;
        private final String configurationName;
        private final FactorioToolchain.Paths installation;
        private final FactorioDapRestart restart = new FactorioDapRestart();
        private final Object restartData;
        private FactorioDebugProcessHandler handler;
        private FactorioDapLog dapLog;
        public Descriptor(DAPRunConfigurationOptions options, ExecutionEnvironment environment, DescriptorFactory factory) {
            super(options,environment,factory.getServerDefinition());
            settings=options;
            installation = launchPaths(options, environment.getProject(), environment.getRunProfile() instanceof Configuration own ? own.modModule : "");
            variables=new FactorioDebugVariables(() -> FactorioSettings.get(environment.getProject()).hideDebugAddresses);
            setVariableSupport(variables);
            configurationName=environment.getRunProfile().getName();
            restartData=environment.getUserData(RESTART_DATA);
            // Ephemeral launch data must not survive a later manual rerun or be persisted.
            environment.putUserData(RESTART_DATA,null);
        }
        private synchronized FactorioDapLog fileLog(DAPDebugProcess process, ServerTrace trace) {
            if(trace==ServerTrace.off || !(settings instanceof Options options) || !options.getDapLogToFile()) return null;
            if(dapLog==null) dapLog=new FactorioDapLog(options::logDirectory,configurationName,
                path -> process.print("DAP log: "+path,com.intellij.execution.ui.ConsoleViewContentType.SYSTEM_OUTPUT),
                failure -> process.print("DAP file logging disabled: "+failure.getMessage(),com.intellij.execution.ui.ConsoleViewContentType.ERROR_OUTPUT));
            return dapLog;
        }
        private synchronized void closeFileLog() { if(dapLog!=null) dapLog.close(); }
        @Override public ProcessHandler startServer() throws com.intellij.execution.ExecutionException {
            // Generic LSP4IJ configurations bypass the Factorio configuration check.
            String problem = FactorioCompatibility.debugProblem();
            if (problem != null) throw new com.intellij.execution.ExecutionException(problem);
            handler = new FactorioDebugProcessHandler(adapterCommand(installation.factorio, settings.getWorkingDirectory()));
            handler.onStopRequested(restart::cancel);
            com.intellij.execution.process.ProcessTerminatedListener.attach(handler);
            return handler;
        }
        @Override public com.redhat.devtools.lsp4ij.dap.client.DAPClient createClient(DAPDebugProcess process, Map<String,Object> parameters, boolean debug, DebugMode mode, com.redhat.devtools.lsp4ij.settings.ServerTrace trace, com.redhat.devtools.lsp4ij.dap.client.DAPClient parent) {
            var profiling = parent == null ? FactorioProfiling.install(process, installation.dataDirectory()) : new FactorioProfileSession(path -> {}, message -> {});
            var client = new com.redhat.devtools.lsp4ij.dap.client.DAPClient(process, parameters, debug, mode, trace, parent) {
                private final java.util.concurrent.atomic.AtomicBoolean disposing = new java.util.concurrent.atomic.AtomicBoolean();
                private final java.util.concurrent.CompletableFuture<Void> protocolClosed = new java.util.concurrent.CompletableFuture<>();
                private volatile boolean listeningStarted;
                private final FactorioDapShutdown shutdown = new FactorioDapShutdown(this::getDebugProtocolServer,
                        this::isSupportsTerminateRequest, () -> { if (handler != null) handler.stopAdapter(); else dispose(); });
                @Override protected org.eclipse.lsp4j.jsonrpc.Launcher<? extends org.eclipse.lsp4j.debug.services.IDebugProtocolServer> createLauncher(
                        java.util.function.UnaryOperator<org.eclipse.lsp4j.jsonrpc.MessageConsumer> wrapper,
                        java.io.InputStream in,java.io.OutputStream out,java.util.concurrent.ExecutorService executor) {
                    var log=fileLog(process,trace);
                    var events = FactorioProfiling.events(profiling, FactorioDapLog.route(log,trace,
                        text -> process.print(text,com.intellij.execution.ui.ConsoleViewContentType.SYSTEM_OUTPUT),
                        error -> process.print(error,com.intellij.execution.ui.ConsoleViewContentType.ERROR_OUTPUT)));
                    var delegate = super.createLauncher(consumer -> events.apply(message -> {
                        shutdown.observe(message);
                        consumer.consume(message);
                    }),in,out,executor);
                    profiling.connect(method -> delegate.getRemoteEndpoint().request(method,
                            "startProfile".equals(method)
                                    ? Map.of("show_hook_events", false)
                                    : Map.of()));
                    var server=variables.filterServer(delegate.getRemoteProxy());
                    return new org.eclipse.lsp4j.jsonrpc.Launcher<org.eclipse.lsp4j.debug.services.IDebugProtocolServer>() {
                        @Override public org.eclipse.lsp4j.debug.services.IDebugProtocolServer getRemoteProxy() { return server; }
                        @Override public org.eclipse.lsp4j.jsonrpc.RemoteEndpoint getRemoteEndpoint() { return delegate.getRemoteEndpoint(); }
                        @Override public java.util.concurrent.Future<Void> startListening() {
                            var listening = delegate.startListening();
                            listeningStarted = true;
                            ApplicationManager.getApplication().executeOnPooledThread(() -> {
                                try { listening.get(); }
                                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                                catch (java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException closed) { /* Transport ended. */ }
                                finally {
                                    if (handler == null || !handler.getProcess().isAlive()) shutdown.exited();
                                    protocolClosed.complete(null);
                                    dispose();
                                }
                            });
                            return listening;
                        }
                    };
                }
                @Override public java.util.concurrent.CompletableFuture<org.eclipse.lsp4j.debug.EvaluateResponse> evaluate(
                        String expression, Integer frameId, String context) {
                    return super.evaluate(expression,frameId,context).exceptionallyCompose(failure ->
                            java.util.concurrent.CompletableFuture.failedFuture(FactorioDapErrors.detailed(failure)));
                }
                @Override public java.util.concurrent.CompletableFuture<Void> connectToServer(com.intellij.openapi.progress.ProgressIndicator indicator) {
                    try {
                        return super.connectToServer(indicator).whenComplete((ignored,failure) -> {
                            if(failure!=null) dispose();
                            else if (parent == null && FactorioProfiling.EXECUTOR_ID.equals(environment.getExecutor().getId())) {
                                // Start only after launch/configurationDone. Keep this choice on
                                // the execution environment so it survives reruns and game restarts
                                // without changing the persisted Run/Debug configuration.
                                profiling.start();
                            }
                        });
                    } catch(RuntimeException failure) { dispose(); throw failure; }
                }
                @Override public void dispose() {
                    profiling.beginShutdown();
                    if (!disposing.compareAndSet(false, true)) return;
                    if (parent != null || handler == null) { releaseClient(); return; }
                    if (handler.getProcess().isAlive()) shutdown.stop();
                    ApplicationManager.getApplication().executeOnPooledThread(() -> {
                        // waitFor includes IntelliJ's stdout readers. The DAP parser must
                        // then consume their final messages before its pipes are closed.
                        handler.waitFor(15_000);
                        shutdown.exited();
                        try { if (listeningStarted) protocolClosed.get(5, java.util.concurrent.TimeUnit.SECONDS); }
                        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                        catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException closed) { /* Bounded cleanup. */ }
                        finally { releaseClient(); }
                    });
                }
                private void releaseClient() {
                    profiling.close();
                    try { super.dispose(); } finally { if(parent==null) closeFileLog(); }
                }
                @Override public void terminate() {
                    profiling.beginShutdown();
                    shutdown.stop();
                }
                @Override public void terminated(org.eclipse.lsp4j.debug.TerminatedEventArguments args) {
                    profiling.beginShutdown();
                    if (parent==null && handler!=null && FactorioDapRestart.isRequested(args.getRestart())) {
                        if (restart.request(args.getRestart())) {
                            process.print("Factorio requested a restart. Waiting for the game to exit...",
                                    com.intellij.execution.ui.ConsoleViewContentType.SYSTEM_OUTPUT);
                            restartAfterExit(process);
                            shutdown.terminated(true);
                        } else shutdown.terminated(false);
                        // Duplicate events and events arriving after Stop must not launch again.
                        return;
                    }
                    shutdown.terminated(false);
                    // Factorio is its own adapter. FDE already sent disconnect, and notifying
                    // LSP4IJ while the process is alive would send a second request on 0.31.
                    if (parent == null && handler != null) {
                        handler.getProcess().onExit().thenRun(() -> super.terminated(args));
                    } else {
                        super.terminated(args);
                    }
                }
            };
            // The IDE's Stop action can destroy the process before DAPDebugProcess.stop.
            if (parent == null && handler != null) {
                handler.onStopRequested(() -> {
                    restart.cancel();
                    profiling.beginShutdown();
                });
                if (handler.isProcessTerminating() || handler.isProcessTerminated()) profiling.beginShutdown();
                handler.onStop(client::terminate);
            }
            if (parent == null) FactorioRepl.install(process);
            return client;
        }
        @Override public Map<String,Object> getDapParameters() {
            var type = new com.google.gson.reflect.TypeToken<Map<String,Object>>(){}.getType();
            Map<String,Object> parameters=PathsAndMods.JSON.fromJson(settings.getDapParameters(),type);
            applyHome(parameters, installation);
            parameters.putIfAbsent("followSymlinks",true);
            // Also correct saved launch configurations from releases that forced this on.
            // Evaluation errors must return to the caller, without a nested exception stop.
            parameters.put("hookDebugConsole",false);
            if (restartData!=null) parameters.put("__restart",restartData);
            return parameters;
        }
        private void restartAfterExit(DAPDebugProcess process) {
            ApplicationManager.getApplication().executeOnPooledThread(() -> {
                // Wait for the process handler as well as the OS process: IDEA must finish
                // the old session and Factorio must release its write-data lock first.
                if (!handler.waitFor(15_000)) {
                    restart.cancel();
                    process.print("Factorio did not exit within 15 seconds; automatic restart cancelled.",
                            com.intellij.execution.ui.ConsoleViewContentType.ERROR_OUTPUT);
                    handler.destroyProcess();
                    return;
                }
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (environment.getProject().isDisposed() || !environment.getProject().isOpen()) {
                        restart.cancel();
                        return;
                    }
                    // IntelliJ clears the environment's content when the tab is disposed.
                    // A tab reused by another launch must not be taken back by this restart.
                    var content = environment.getContentToReuse();
                    if (content == null || content.getProcessHandler() != handler) {
                        restart.cancel();
                        return;
                    }
                    Object data=restart.take();
                    if (data==null) return;
                    var next=restartEnvironment(environment,content,data);
                    ExecutionManager.getInstance(environment.getProject()).restartRunProfile(next);
                });
            });
        }
        private static ExecutionEnvironment restartEnvironment(ExecutionEnvironment previous,
                com.intellij.execution.ui.RunContentDescriptor content,Object data) {
            var next=new ExecutionEnvironmentBuilder(previous).contentToReuse(content).build();
            next.putUserData(RESTART_DATA,data);
            return next;
        }
        @Override public FileType getFileType() { return FileTypeManager.getInstance().getFileTypeByExtension("lua"); }
        @Override public boolean isDebuggableFile(VirtualFile file, Project project) { return FactorioSettings.servicesEnabled(project) && "lua".equals(file.getExtension()); }
        @Override public DAPBreakpointHandlerBase<?> createBreakpointHandler(XDebugSession session,Project project) { return new Handler(session,this,project); }
        @Override public XDebuggerEditorsProvider createDebuggerEditorsProvider(FileType type,DAPDebugProcess process) {
            // Lua PSI fragments produced mismatched documents in the spike. DAP evaluates raw text.
            return new DAPDebuggerEditorsProvider(PlainTextFileType.INSTANCE,process) {
                @Override public com.intellij.openapi.editor.Document createDocument(Project project, XExpression expression, com.intellij.psi.PsiElement context, com.intellij.xdebugger.evaluation.EvaluationMode mode) {
                    return com.intellij.openapi.editor.EditorFactory.getInstance().createDocument(expression.getExpression());
                }
            };
        }
    }
    public static final class Breakpoint extends DAPBreakpointTypeBase<DAPBreakpointProperties> {
        public Breakpoint() { super("softwareforge-factorio-line", "Factorio Lua Breakpoints"); }
        @Override public DAPBreakpointProperties createBreakpointProperties(VirtualFile file,int line) { return new DAPBreakpointProperties(); }
        static boolean accepts(Project project, VirtualFile file) {
            return "lua".equals(file.getExtension()) && FactorioSettings.servicesEnabled(project);
        }
        @Override public boolean canPutAt(VirtualFile file,int line,Project project) { return accepts(project, file); }
        @Override public int getPriority() { return 1000; }
    }
    public static final class Handler extends DAPBreakpointHandlerBase<XLineBreakpoint<DAPBreakpointProperties>> {
        public Handler(XDebugSession session,DebugAdapterDescriptor descriptor,Project project) { super(Breakpoint.class,session,descriptor,project); }
    }
}
