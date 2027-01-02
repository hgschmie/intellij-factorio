package de.softwareforge.factorio;

import com.cppcxy.ide.lsp.*;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.lang.Language;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileDocumentManagerListener;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiManager;
import com.intellij.util.Alarm;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.redhat.devtools.lsp4ij.*;
import com.redhat.devtools.lsp4ij.client.LanguageClientImpl;
import com.redhat.devtools.lsp4ij.client.features.*;
import com.redhat.devtools.lsp4ij.features.workspaceFolder.WorkspaceFolderStrategy;
import com.redhat.devtools.lsp4ij.server.*;
import com.redhat.devtools.lsp4ij.server.definition.*;
import com.tang.intellij.lua.editor.LuaGutterCacheManager;
import org.eclipse.lsp4j.*;
import org.eclipse.lsp4j.services.LanguageServer;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/** One independent analyzer and locale index per mod; definitions live only for this project. */
@Service(Service.Level.PROJECT)
public final class FactorioServerManager implements Disposable {
    private final Project project;
    private final Alarm configAlarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, this);
    private final Set<Path> pendingConfigRoots = new HashSet<>();
    private final Alarm syncAlarm = new Alarm(Alarm.ThreadToUse.POOLED_THREAD, this);
    private final ExecutorService lifecycleExecutor = AppExecutorUtil.createBoundedApplicationPoolExecutor("Factorio language services",1);
    private volatile boolean projectDiagnosticsRequested;
    private volatile List<ModLanguageScope> scopes = List.of();
    private volatile Set<Path> failedRoots = Set.of();
    private Map<Path, Definitions.Setup> lastSetup = Map.of();
    private List<Path> publishedOwnedRoots = List.of();
    private final Map<String, Definition> definitions = new LinkedHashMap<>();
    private volatile boolean disposed;
    public FactorioServerManager(Project project) {
        this.project = project;
        EditorFactory.getInstance().getEventMulticaster().addDocumentListener(new DocumentListener() {
            @Override public void documentChanged(DocumentEvent event) { scheduleSync(); }
        }, this);
        project.getMessageBus().connect(this).subscribe(com.intellij.openapi.vfs.VirtualFileManager.VFS_CHANGES,
            new com.intellij.openapi.vfs.newvfs.BulkFileListener() {
                private final Set<Path> changedConfigs = new HashSet<>();
                private void collect(List<? extends com.intellij.openapi.vfs.newvfs.events.VFileEvent> events) {
                    for (var event : events) {
                        Path path = Path.of(event.getPath());
                        if (Set.of(".emmyrc.json", ".luarc.json", ".emmyrc.lua").contains(path.getFileName().toString()))
                            changedConfigs.add(ModLanguageScope.canonical(path.getParent()));
                        // For rename/move events, getPath can still refer to the old location.
                        var file = event.getFile();
                        if (file != null && file.isValid() && Set.of(".emmyrc.json", ".luarc.json", ".emmyrc.lua").contains(file.getName()))
                            changedConfigs.add(ModLanguageScope.canonical(Path.of(file.getParent().getPath())));
                    }
                }
                @Override public void before(List<? extends com.intellij.openapi.vfs.newvfs.events.VFileEvent> events) {
                    changedConfigs.clear();
                    collect(events);
                }
                @Override public void after(List<? extends com.intellij.openapi.vfs.newvfs.events.VFileEvent> events) {
                    collect(events);
                    if (changedConfigs.isEmpty()) return;
                    var roots = Set.copyOf(changedConfigs);
                    changedConfigs.clear();
                    onEdt(() -> {
                        if (disposed || project.isDisposed()) return;
                        pendingConfigRoots.addAll(roots);
                        configAlarm.cancelAllRequests();
                        configAlarm.addRequest(() -> {
                            var pending = Set.copyOf(pendingConfigRoots);
                            pendingConfigRoots.clear();
                            restartLuaRoots(pending);
                        }, 300);
                    });
                }
            });
        project.getMessageBus().connect(this).subscribe(FileDocumentManagerListener.TOPIC, new FileDocumentManagerListener() {
            @Override public void beforeDocumentSaving(com.intellij.openapi.editor.Document document) { scheduleSync(); }
        });
    }
    public static FactorioServerManager get(Project project) { return project.getService(FactorioServerManager.class); }
    private String id(ModLanguageScope scope, boolean lua) {
        return "de.softwareforge.factorio." + (lua ? "lua." : "locale.") + ModLanguageScope.identity(Toolkit.root(project),scope.root());
    }
    public String luaServer(Path file) {
        if (disposed || !FactorioSettings.servicesEnabled(project)) return null;
        var owner = ModLanguageScope.owner(scopes,file,true);
        if (owner != null) return id(owner,true);
        // Reserve discovered mod files during configuration so the default server cannot claim them.
        var pending = FactorioModules.get(project).mods().stream()
            .filter(m -> !failedRoots.contains(m.root()) && file.startsWith(m.root()))
            .max(Comparator.comparingInt(m -> m.root().getNameCount())).orElse(null);
        return pending == null ? null : "de.softwareforge.factorio.lua." + ModLanguageScope.identity(Toolkit.root(project),pending.root());
    }
    private List<Path> ownedRoots() {
        if (disposed || !FactorioSettings.servicesEnabled(project)) return List.of();
        var roots = new LinkedHashSet<Path>();
        // Match the file-routing reservation before definition generation finishes.
        for (var mod : FactorioModules.get(project).mods()) {
            if (!failedRoots.contains(mod.root())) roots.add(mod.root());
        }
        scopes.forEach(scope -> roots.addAll(scope.roots(true)));
        return List.copyOf(roots);
    }
    public static final class Routing implements EmmyLuaServerProvider {
        @Override public List<Path> getOwnedRoots(Project project) {
            return get(project).ownedRoots();
        }
        @Override public String getServerId(Project project, VirtualFile file) {
            return get(project).luaServer(filePath(file));
        }
    }
    private boolean owns(ModLanguageScope scope, Path file, boolean lua) {
        return scope.equals(ModLanguageScope.owner(scopes,file,lua));
    }
    // Registry listeners update Swing synchronously. Queue before acquiring any
    // manager lock; waiting for the EDT while holding it can deadlock disposal.
    private static void onEdt(Runnable operation) {
        var application = ApplicationManager.getApplication();
        if (application.isDispatchThread()) operation.run();
        else application.invokeLater(operation, ModalityState.any());
    }
    public void configure(List<ModLanguageScope> next) {
        configure(next, Set.of(), Map.of());
    }
    void configure(List<ModLanguageScope> next, Set<Path> failed, Map<Path, Definitions.Setup> requested) {
        var snapshot = new ArrayList<>(next);
        var unavailable = new HashSet<>(failed);
        var settings = Map.copyOf(requested);
        onEdt(() -> {
            // A dependency may be mid-rewrite. Keep an existing server, but never cross installations.
            for (var scope : scopes) {
                Path root = scope.root();
                var setup = settings.get(root);
                if (unavailable.contains(root) && setup != null && setup.equals(lastSetup.get(root))) {
                    snapshot.add(scope);
                    unavailable.remove(root);
                }
            }
            lastSetup = settings;
            failedRoots = Set.copyOf(unavailable);
            configureOnEdt(snapshot);
        });
    }
    /** Releases startup reservations after cancellation without discarding working servers. */
    void releasePending() {
        onEdt(() -> {
            if (disposed || project.isDisposed()) return;
            var pending = new HashSet<Path>();
            FactorioModules.get(project).mods().forEach(mod -> pending.add(mod.root()));
            scopes.forEach(scope -> pending.remove(scope.root()));
            failedRoots = Set.copyOf(pending);
            configureOnEdt(scopes);
        });
    }
    private synchronized void configureOnEdt(List<ModLanguageScope> next) {
        ApplicationManager.getApplication().assertIsDispatchThread();
        if (disposed || project.isDisposed()) return;
        var old = scopes;
        scopes = List.copyOf(next);
        if (!old.equals(next)) FactorioFileTypes.rootsChanged();
        FactorioProblems.get(project).configure(next.stream().map(this::problemModule).toList());
        var desired = new LinkedHashMap<String,Definition>();
        for (var scope : next) for (boolean lua : List.of(true,false)) {
            String id = id(scope,lua);
            var existing = definitions.get(id);
            var replacement = new Definition(scope,lua);
            desired.put(id, existing != null && existing.fingerprint.equals(replacement.fingerprint) ? existing : replacement);
        }
        var registry = LanguageServersRegistry.getInstance();
        for (var entry : definitions.entrySet()) if (desired.get(entry.getKey()) != entry.getValue()) {
            entry.getValue().active = false;
            if(entry.getValue().features!=null) entry.getValue().features.clearProblems();
            registry.removeServerDefinition(project,entry.getValue());
        }
        for (var entry : desired.entrySet()) if (definitions.get(entry.getKey()) != entry.getValue()) {
            var d = entry.getValue();
            DocumentMatcher matcher = (file,p) -> d.isEnabled(p) && owns(d.scope,filePath(file),d.lua) && accepts(file,d.lua);
            registry.registerAssociation(d,new ServerLanguageMapping(Objects.requireNonNull(Language.findLanguageByID("Lua")),d.getId(),"lua",matcher));
            if (!d.lua) {
                registry.registerAssociation(d,new ServerFileNamePatternMapping(List.of("*.cfg"),d.getId(),"factorio-locale",matcher));
                registry.registerAssociation(d,new ServerFileNamePatternMapping(List.of("changelog.txt"),d.getId(),"factorio-changelog",matcher));
            }
            registry.addServerDefinition(project,d,null);
        }
        definitions.clear(); definitions.putAll(desired);
        var ownedRoots = ownedRoots();
        boolean ownershipChanged = !publishedOwnedRoots.equals(ownedRoots);
        if (ownershipChanged) {
            publishedOwnedRoots = ownedRoots;
            com.cppcxy.ide.lsp.EmmyLuaServerRouting.ownershipChanged(project);
        }
        if (ownershipChanged || !old.equals(next)) refreshEditors();
        scheduleSync();
        if(projectDiagnosticsRequested) queueServices(List.copyOf(definitions.values()),false);
    }
    private FactorioProblemsModel.Module problemModule(ModLanguageScope scope) {
        String name=FactorioModules.get(project).mods().stream().filter(m->m.root().equals(scope.root()))
            .map(ModDiscovery.Mod::module).findFirst().orElse(scope.name());
        return new FactorioProblemsModel.Module(scope.root(),name);
    }
    private static Path filePath(VirtualFile file) {
        String path = file.getCanonicalPath();
        return Path.of(path == null ? file.getPath() : path);
    }
    private boolean hasModResource(FactorioFileTypes.Resource resource) {
        return scopes.stream().anyMatch(scope -> resource.belongsTo(scope.root())
            || scope.dependencies().stream().anyMatch(resource::belongsTo));
    }
    boolean recognizes(FactorioFileTypes.Resource resource) {
        // Highlight locale files in the game's data library without adding it to FMTK's mod workspace.
        return hasModResource(resource) || (resource.locale() && scopes.stream()
            .anyMatch(scope -> scope.libraries().stream().anyMatch(resource::belongsTo)));
    }
    private boolean accepts(VirtualFile file, boolean lua) {
        if ("lua".equals(file.getExtension())) return true;
        if (lua) return false;
        var resource = FactorioFileTypes.candidate(file);
        return resource != null && hasModResource(resource);
    }
    public void retain(List<ModDiscovery.Mod> mods) {
        var snapshot = List.copyOf(mods);
        onEdt(() -> configureOnEdt(scopes.stream().filter(s -> snapshot.stream().anyMatch(m -> m.root().equals(s.root()))).toList()));
    }
    public void startServices() { onEdt(this::startServicesOnEdt); }
    private synchronized void startServicesOnEdt() {
        if (disposed || project.isDisposed() || !FactorioSettings.canRequestServices(project)) return;
        // IntelliJ can restore the Problems tab before Automatic mode discovers any mods.
        // configureOnEdt honors this request as each module becomes available.
        projectDiagnosticsRequested = true;
        if (!definitions.isEmpty()) queueServices(List.copyOf(definitions.values()), false);
    }
    private void queueServices(List<Definition> requested,boolean restart) {
        if(disposed)return;
        try { lifecycleExecutor.execute(()->{
            // Registry/UI changes stay on EDT. Starting a server may inspect PSI
            // and perform blocking I/O, so it must run outside EDT and manager locks.
            for(var definition:requested) {
                if(disposed || project.isDisposed())return;
                if(!definition.isEnabled(project))continue;
                try {
                    var features=definition.features;
                    var status=features==null ? ServerStatus.none : features.getServerStatus();
                    if(!restart && (status==ServerStatus.started || status==ServerStatus.starting))continue;
                    LanguageServerManager.getInstance(project).start(definition,
                        new LanguageServerManager.StartOptions().setForceStart(true)
                            .setForceRestart(restart).setWillEnable(false));
                } catch(RuntimeException error) {
                    onEdt(()->{if(!disposed && !project.isDisposed() && definition.active)
                        FactorioActions.report(project,"Cannot start "+definition.getDisplayName()+": "+error.getMessage(),true);});
                }
            }
        }); } catch(RejectedExecutionException error) {
            if(!disposed)throw error;
        }
    }
    public void restart() {
        onEdt(this::restartOnEdt);
    }
    private synchronized void restartOnEdt() {
        if (disposed || project.isDisposed()) return;
        configureOnEdt(scopes);
        queueServices(List.copyOf(definitions.values()),true);
        refreshEditors();
    }
    private synchronized void restartLuaRoots(Set<Path> roots) {
        if (disposed || project.isDisposed()) return;
        queueServices(definitions.values().stream().filter(d->d.lua && roots.contains(d.scope.root())).toList(),true);
    }
    private void refreshEditors() {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed || project.isDisposed()) return;
            for (VirtualFile file : FileEditorManager.getInstance(project).getOpenFiles()) {
                LuaGutterCacheManager.INSTANCE.clearCache(project, file.getUrl());
                var psi = PsiManager.getInstance(project).findFile(file);
                if (psi != null) {
                    if (LSPFileSupport.hasSupport(psi)) LSPFileSupport.getSupport(psi).dispose();
                    DaemonCodeAnalyzer.getInstance(project).restart(psi, "Factorio language services changed");
                }
            }
        });
    }
    private void scheduleSync() {
        if (disposed || project.isDisposed()) return;
        syncAlarm.cancelAllRequests(); syncAlarm.addRequest(this::syncDependencies,250);
    }
    private record Buffer(String uri, Path path, String text, long stamp, String language) {}
    private void syncDependencies() {
        if (disposed || project.isDisposed()) return;
        var buffers = ReadAction.computeBlocking(() -> {
            var result = new ArrayList<Buffer>();
            var documents = FileDocumentManager.getInstance();
            for (var document : documents.getUnsavedDocuments()) {
                var file = documents.getFile(document);
                if (file != null && accepts(file,false)) result.add(new Buffer(file.getUrl(),filePath(file),document.getText(),document.getModificationStamp(),
                    file.getName().endsWith(".lua") ? "lua" : file.getName().equals("changelog.txt") ? "factorio-changelog" : "factorio-locale"));
            }
            return result;
        });
        synchronized (this) {
            for (var d : definitions.values()) if (d.features != null) d.features.sync(buffers);
        }
    }
    @Override public void dispose() {
        List<Definition> removed;
        synchronized (this) {
            disposed = true;
            if (!scopes.isEmpty()) FactorioFileTypes.rootsChanged();
            scopes = List.of();
            removed = List.copyOf(definitions.values());
            removed.forEach(d -> d.active = false);
            definitions.clear();
        }
        lifecycleExecutor.shutdownNow();
        // Do not expire this callback with the project: global registry cleanup
        // must still run when project disposal originated on a background thread.
        onEdt(() -> removed.forEach(d -> LanguageServersRegistry.getInstance().removeServerDefinition(project,d)));
    }
    private final class Definition extends LanguageServerDefinition {
        final ModLanguageScope scope;
        final FactorioProblemsModel.Module problemModule;
        final boolean lua;
        final List<String> command;
        final String fingerprint;
        volatile boolean active = true;
        volatile Features features;
        Definition(ModLanguageScope scope, boolean lua) {
            super(id(scope,lua), scope.name() + (lua ? " — EmmyLua" : " — Factorio locale"), "Per-mod Factorio language service",false,60,false);
            this.scope=scope; this.lua=lua; this.problemModule=problemModule(scope);
            command = lua ? List.of(EmmyLuaAnalyzerAdaptor.INSTANCE.getEmmyLuaLanguageServer(),"--editor","intellij","--log-level",ApplicationManager.getApplication().isUnitTestMode() ? "debug" : "info","--log-path",scope.workspace().getParent().resolve("logs/"+scope.name()).toString(),"--resources-path",scope.workspace().getParent().resolve("data-"+scope.name()).resolve("emmylua_ls/resources").toString())
                : List.copyOf(Toolkit.command(project,"lsp","--stdio"));
            fingerprint = scope.toString()+command+problemModule;
        }
        @Override public boolean isEnabled(Project p) { return p == project && active && !disposed && FactorioSettings.servicesEnabled(p) && super.isEnabled(p); }
        @Override public StreamConnectionProvider createConnectionProvider(Project p) {
            var provider = new OSProcessStreamConnectionProvider();
            var line = new GeneralCommandLine(command).withWorkDirectory((lua ? scope.root() : scope.workspace()).toFile());
            // Match the analyzer's default resource location as well as --resources-path:
            // its extraction guard checks the default version marker.
            String data=scope.workspace().getParent().resolve("data-"+scope.name()).toString();
            if (lua) {
                line.withEnvironment("XDG_DATA_HOME",data).withEnvironment("LOCALAPPDATA",data);
                // Global analyzer configs append roots/libraries; keep this process's
                // config search separate so they cannot reconnect unrelated mods.
                String home=scope.workspace().getParent().resolve("home-"+scope.name()).toString();
                line.withEnvironment("HOME",home).withEnvironment("USERPROFILE",home)
                    .withEnvironment("XDG_CONFIG_HOME",home).withEnvironment("APPDATA",home)
                    .withEnvironment("EMMYLUALS_CONFIG",scope.workspace().resolve("no-external-config").toString());
            }
            provider.setCommandLine(line); return provider;
        }
        @Override public Class<? extends LanguageServer> getServerInterface() { return lua ? EmmyLuaCustomApi.class : LanguageServer.class; }
        @Override public LSPClientFeatures createClientFeatures() {
            // Settings/installer inspection also calls this factory without a
            // wrapper. Publish only the features of a real lifecycle callback.
            return new Features(this);
        }
        @Override public LanguageClientImpl createLanguageClient(Project p) {
            return new LanguageClientImpl(p) {
                @Override public CompletableFuture<List<Object>> configuration(ConfigurationParams params) {
                    // Never inherit project-wide LSP4IJ settings into an isolated mod server.
                    var settings = new ArrayList<Object>();
                    for (var item : params.getItems()) {
                        boolean matches = item.getScopeUri() == null;
                        if (!matches) {
                            try { matches = scope.root().equals(ModLanguageScope.canonical(Path.of(URI.create(item.getScopeUri())))); }
                            catch (IllegalArgumentException ignored) { /* Unsupported resource scope. */ }
                        }
                        settings.add(lua && matches && "emmylua".equals(item.getSection()) ? scope.config().deepCopy() : null);
                    }
                    return CompletableFuture.completedFuture(settings);
                }
                @Override public CompletableFuture<Void> registerCapability(RegistrationParams params) {
                    for (var registration : params.getRegistrations()) if (registration.getMethod().equals("workspace/didChangeWatchedFiles")) registration.setRegisterOptions(scope.watchers(lua));
                    return super.registerCapability(params);
                }
                @Override public void publishDiagnostics(PublishDiagnosticsParams params) {
                    try { if (active && owns(scope,Path.of(URI.create(params.getUri())),lua)) super.publishDiagnostics(params); }
                    catch (IllegalArgumentException ignored) { /* Non-file server resources have no editor owner. */ }
                }
            };
        }
    }
    private final class Features extends LSPClientFeatures {
        private final Definition definition;
        private final Map<String,Long> stamps = new HashMap<>();
        private final Map<String,Integer> versions = new HashMap<>();
        private boolean ready;
        private volatile Object problemSession;
        Features(Definition definition) {
            this.definition=definition;
            setDiagnosticFeature(new LSPDiagnosticFeature() {
                @Override public void diagnosticsUpdated(VirtualFile file,List<Diagnostic> diagnostics) {
                    if(Features.this.isEnabled(file)) FactorioProblems.get(project).update(problemSession,
                        definition.problemModule,file,diagnostics,this,definition.lua?"EmmyLua":"Factorio locale/changelog");
                }
            });
            // LSP4IJ formatting can select a server through its feature rather than
            // the normal file-aware accessor. Keep that path inside this mod too.
            setFormattingFeature(new LSPFormattingFeature() {
                @Override public boolean isEnabled(com.intellij.psi.PsiFile file) {
                    return file.getVirtualFile() != null && Features.this.isEnabled(file.getVirtualFile())
                        && super.isEnabled(file);
                }
            });
            setWorkspaceFolderFeature(new LSPWorkspaceFolderFeature() {
                @Override protected WorkspaceFolderStrategy createStrategy() {
                    return new WorkspaceFolderStrategy() {
                        @Override public boolean sendAllFoldersOnInitialization() { return true; }
                        @Override public List<WorkspaceFolder> getWorkspaceFolders(Project p, FileUriSupport uri) {
                            var roots = definition.lua ? List.of(definition.scope.root()) : definition.scope.roots(false);
                            return roots.stream().map(path -> new WorkspaceFolder(path.toUri().toString(),path.getFileName().toString())).toList();
                        }
                        @Override public WorkspaceFolder getWorkspaceFolderForFile(VirtualFile f,Project p,FileUriSupport uri) { return null; }
                    };
                }
            });
        }
        @Override public boolean isEnabled(VirtualFile file) { return definition.active && owns(definition.scope,filePath(file),definition.lua) && accepts(file,definition.lua); }
        @Override public boolean keepServerAlive() { return projectDiagnosticsRequested && definition.isEnabled(project); }
        @Override public void initializeParams(InitializeParams params) {
            // Native module files supply preferences; this client supplies only Factorio integration.
            params.getCapabilities().getWorkspace().setConfiguration(definition.lua);
            // IntelliJ runs Backgroundable progress synchronously in unit-test mode;
            // LSP4IJ's progress consumer then blocks its own notification queue.
            if (ApplicationManager.getApplication().isUnitTestMode()) params.getCapabilities().getWindow().setWorkDoneProgress(false);
        }
        @Override public synchronized void handleServerStatusChanged(ServerStatus status) {
            ready = status == ServerStatus.started;
            if(status==ServerStatus.starting || status==ServerStatus.started) {
                if(problemSession==null)problemSession=FactorioProblems.get(project).register(definition.problemModule);
            } else if(status==ServerStatus.stopping || status==ServerStatus.stopped) clearProblems();
            stamps.clear(); versions.clear();
            if (ready) scheduleSync();
            // The wrapper is attached before LSP4IJ invokes this callback. The
            // volatile publication also makes that attachment visible to startup.
            definition.features=this;
        }
        synchronized void clearProblems() {
            Object previous=problemSession; problemSession=null;
            FactorioProblems.get(project).remove(previous);
        }
        @Override public void dispose() { clearProblems(); super.dispose(); }
        synchronized void sync(List<Buffer> buffers) {
            if (!ready || !definition.active) return;
            var server = getLanguageServer(); if (server == null) return;
            var retained = new HashSet<String>();
            for (var buffer : buffers) {
                if (definition.lua && !buffer.language.equals("lua")) continue;
                if (!definition.scope.includes(buffer.path,definition.lua) || owns(definition.scope,buffer.path,definition.lua)) continue;
                retained.add(buffer.uri);
                if (Objects.equals(stamps.get(buffer.uri),buffer.stamp)) continue;
                int version = versions.getOrDefault(buffer.uri,0)+1;
                if (!stamps.containsKey(buffer.uri)) server.getTextDocumentService().didOpen(new DidOpenTextDocumentParams(new TextDocumentItem(buffer.uri,buffer.language,version,buffer.text)));
                else server.getTextDocumentService().didChange(new DidChangeTextDocumentParams(new VersionedTextDocumentIdentifier(buffer.uri,version),List.of(new TextDocumentContentChangeEvent(buffer.text))));
                stamps.put(buffer.uri,buffer.stamp); versions.put(buffer.uri,version);
            }
            for (String uri : new ArrayList<>(stamps.keySet())) if (!retained.contains(uri)) {
                server.getTextDocumentService().didClose(new DidCloseTextDocumentParams(new TextDocumentIdentifier(uri)));
                stamps.remove(uri); versions.remove(uri);
            }
        }
    }
}
