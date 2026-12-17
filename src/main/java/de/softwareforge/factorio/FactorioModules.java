package de.softwareforge.factorio;

import com.intellij.ide.projectView.ProjectView;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.*;
import com.intellij.ProjectTopics;
import com.intellij.openapi.vfs.*;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.progress.*;
import com.intellij.openapi.startup.StartupActivity;
import com.intellij.util.Alarm;
import java.nio.file.*;
import java.util.*;

@Service(Service.Level.PROJECT)
public final class FactorioModules implements Disposable {
    private final Project project;
    private final Alarm alarm=new Alarm(Alarm.ThreadToUse.POOLED_THREAD,this);
    private volatile ModDiscovery.Result snapshot=new ModDiscovery.Result(List.of(),List.of());
    private volatile Map<Path, ModLocation> locations = Map.of();
    private volatile List<Object> previousFingerprint = List.of();
    private volatile ProgressIndicator running;
    private boolean started;
    private boolean compatibilityReported;
    public FactorioModules(Project project) { this.project=project; }
    public static FactorioModules get(Project project) { return project.getService(FactorioModules.class); }
    public List<ModDiscovery.Mod> mods() { return snapshot.mods(); }
    public List<String> errors() { return snapshot.errors(); }
    public ModDiscovery.Mod containing(Path path) { return ModDiscovery.containing(mods(),path); }
    public Module module(ModDiscovery.Mod mod) { return ModuleManager.getInstance(project).findModuleByName(mod.module()); }
    ModLocation location(Module module, VirtualFile root) {
        if (locations.isEmpty()) return null;
        if (module != null) {
            return locations.values().stream().filter(l -> l.mod().module().equals(module.getName())).findFirst().orElse(null);
        }
        if (root == null || !root.isDirectory() || !root.isInLocalFileSystem()) return null;
        String path = root.getCanonicalPath();
        return path == null ? null : locations.get(Path.of(path));
    }
    public String dependencies(ModDiscovery.Mod mod) {
        Module m=module(mod); var s=m==null?null:FactorioModuleSettings.get(m);
        return s!=null&&s.overrideDependencies?s.dependencies:FactorioSettings.get(project).dependencies;
    }
    public String packageConfig(ModDiscovery.Mod mod) {
        Module m=module(mod); var s=m==null?null:FactorioModuleSettings.get(m);
        return s!=null&&s.overridePackageConfig?s.packageConfig:FactorioSettings.get(project).packageConfig;
    }
    public void start() {
        if(started)return; started=true;
        var bus=project.getMessageBus().connect(this);
        bus.subscribe(ProjectTopics.PROJECT_ROOTS,new ModuleRootListener(){ @Override public void rootsChanged(ModuleRootEvent event){ schedule(); } });
        bus.subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
            @Override public void before(List<? extends VFileEvent> events) {
                FactorioFileTypes.beforePathsChange(project, events);
            }
            @Override public void after(List<? extends VFileEvent> events) {
                if (events.stream().anyMatch(e -> e.getPath().endsWith("/info.json")
                    || e.getPath().endsWith("/runtime-api.json") || e.getPath().endsWith("/prototype-api.json")
                    || e.getPath().endsWith(".zip") || e instanceof com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent
                    || e instanceof com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent
                    || e instanceof com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent)) schedule();
            }
        });
        schedule();
    }
    public void schedule() { if(!project.isDisposed()){ alarm.cancelAllRequests(); alarm.addRequest(this::reconcile,500); } }
    public void refresh() {
        var candidates=ReadAction.compute(()->{
            var roots=new ArrayList<ModDiscovery.Candidate>();
            for(Module m:ModuleManager.getInstance(project).getModules()) for(var root:ModuleRootManager.getInstance(m).getContentRoots()) roots.add(new ModDiscovery.Candidate(m.getName(),Path.of(root.getPath())));
            return roots;
        });
        String legacy=FactorioSettings.get(project).activeMod;
        var errors = new ArrayList<String>();
        if(!legacy.isBlank()) {
            boolean attached=candidates.stream().anyMatch(c->{try{return c.root().toRealPath().equals(Path.of(legacy).toRealPath());}catch(Exception e){return false;}});
            if(attached)FactorioSettings.get(project).activeMod="";
            else try {
                candidates.add(new ModDiscovery.Candidate("Legacy mod", Path.of(legacy)));
            } catch (InvalidPathException invalid) {
                errors.add("Invalid legacy mod path: " + legacy);
            }
        }
        if(candidates.isEmpty()) candidates.add(new ModDiscovery.Candidate(project.getName(),Toolkit.root(project)));
        var discovered = ModDiscovery.discover(candidates);
        errors.addAll(discovered.errors());
        var previous = snapshot;
        snapshot = new ModDiscovery.Result(discovered.mods(), List.copyOf(errors));
        if (!previous.mods().equals(snapshot.mods())) FactorioFileTypes.rootsChanged();
        refreshLocations();
    }

    // Project tree renderers use this snapshot without probing the filesystem on the UI thread.
    private void refreshLocations() {
        var updated = new HashMap<Path, ModLocation>();
        for (var mod : mods()) {
            var owner = module(mod);
            if (owner == null) continue;
            var paths = FactorioToolchain.forModule(project, owner);
            try {
                updated.put(mod.root(), ModLocation.inspect(mod, paths.modsDirectory()));
            } catch (InvalidPathException invalid) {
                updated.put(mod.root(), ModLocation.inspect(mod, Path.of("mods")));
            }
        }
        if (locations.equals(updated)) return;
        locations = Map.copyOf(updated);
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) ProjectView.getInstance(project).refresh();
        }, project.getDisposed());
    }
    private static void recordFile(List<Object> inputs, Path path) {
        try {
            var attributes = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes.class);
            inputs.add(List.of(path, attributes.lastModifiedTime(), attributes.size()));
        } catch (java.io.IOException | SecurityException unavailable) {
            inputs.add(path);
        }
    }

    // Detect repaired inputs without reading entire archives on unrelated VFS changes.
    private List<Object> fingerprint() {
        var settings = FactorioSettings.get(project);
        var inputs = new ArrayList<Object>(List.of(snapshot, settings.serviceMode,
            settings.libraryIgnoreDir, settings.libraryIgnoreGlobs));
        if (!FactorioSettings.servicesEnabled(project)) return inputs;
        for (var mod : mods()) {
            var paths = FactorioToolchain.forModule(project, module(mod));
            String dependencies = dependencies(mod);
            inputs.add(PathsAndMods.JSON.toJson(paths));
            inputs.add(dependencies);
            try {
                var docs = paths.apiDocsDirectory();
                recordFile(inputs, docs.resolve("runtime-api.json"));
                recordFile(inputs, docs.resolve("prototype-api.json"));
                if (!paths.cli.isBlank()) recordFile(inputs, Path.of(paths.cli));
                for (Path path : PathsAndMods.lines(dependencies)) {
                    Path dependency = Toolkit.root(project).resolve(path);
                    recordFile(inputs, Files.isDirectory(dependency) ? dependency.resolve("info.json") : dependency);
                }
            } catch (InvalidPathException ignored) {
                // Raw settings above still distinguish the invalid input from its correction.
            }
        }
        return inputs;
    }

    void reconcile() {
        // The platform can run a queued task inline. Leave the monitor free for cancellation.
        var setup = prepareSetup();
        if (setup != null) setup.queue();
    }

    private synchronized Task.Backgroundable prepareSetup() {
        if (project.isDisposed()) return null;
        refresh();
        var inputs = fingerprint();
        if (inputs.equals(previousFingerprint)) return null;
        // Record the attempt, including failures. The list identity also identifies superseded jobs.
        previousFingerprint = inputs;
        if (running != null) running.cancel();
        for (String error : errors()) FactorioActions.report(project, error, true);
        String problem = FactorioCompatibility.problem();
        if (problem != null) {
            if (!mods().isEmpty() && !compatibilityReported) {
                compatibilityReported = true;
                FactorioActions.report(project, problem, true);
            }
            return null;
        }
        var manager = FactorioServerManager.get(project);
        if (mods().isEmpty() || !FactorioSettings.servicesEnabled(project)) {
            manager.configure(List.of());
            return null;
        }
        manager.retain(mods());
        return new Task.Backgroundable(project, "Configure Factorio modules", true) {
            @Override public void run(ProgressIndicator indicator) {
                synchronized (FactorioModules.this) {
                    if (project.isDisposed() || inputs != previousFingerprint) return;
                    running = indicator;
                }
                try {
                    Definitions.generate(project, indicator, message -> {});
                } catch (ProcessCanceledException cancelled) {
                    throw cancelled;
                } catch (Exception error) {
                    if (!project.isDisposed() && inputs == previousFingerprint) {
                        FactorioActions.reportAutomaticFailure(project, "Cannot configure Factorio modules: " + error.getMessage(), error);
                    }
                } finally {
                    synchronized (FactorioModules.this) {
                        if (running == indicator) running = null;
                    }
                }
            }
            @Override public void onCancel() {
                if (inputs == previousFingerprint) manager.releasePending();
            }
        };
    }
    @Override public void dispose() {
        var indicator = running;
        if (indicator != null) indicator.cancel();
        if (!mods().isEmpty()) FactorioFileTypes.rootsChanged();
    }
    public static final class Startup implements StartupActivity.DumbAware {
        @Override public void runActivity(Project project) { get(project).start(); }
    }
}
