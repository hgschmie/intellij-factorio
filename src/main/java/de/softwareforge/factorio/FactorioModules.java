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
    private String previousFingerprint="";
    private boolean started;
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
        bus.subscribe(VirtualFileManager.VFS_CHANGES,new BulkFileListener(){ @Override public void after(List<? extends VFileEvent> events){
            if(events.stream().anyMatch(e->e.getPath().endsWith("/info.json") || e instanceof com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent || e instanceof com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent || e instanceof com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent)) schedule();
        }});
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
        if(!legacy.isBlank()) {
            boolean attached=candidates.stream().anyMatch(c->{try{return c.root().toRealPath().equals(Path.of(legacy).toRealPath());}catch(Exception e){return false;}});
            if(attached)FactorioSettings.get(project).activeMod="";
            else candidates.add(new ModDiscovery.Candidate("Legacy mod",Path.of(legacy)));
        }
        if(candidates.isEmpty()) candidates.add(new ModDiscovery.Candidate(project.getName(),Toolkit.root(project)));
        snapshot=ModDiscovery.discover(candidates);
        refreshLocations();
    }

    // Project tree renderers use this snapshot without probing the filesystem on the UI thread.
    private void refreshLocations() {
        var updated = new HashMap<Path, ModLocation>();
        for (var mod : mods()) {
            var owner = module(mod);
            if (owner == null) continue;
            var paths = FactorioToolchain.forModule(project, owner);
            updated.put(mod.root(), ModLocation.inspect(mod, paths.modsDirectory()));
        }
        if (locations.equals(updated)) return;
        locations = Map.copyOf(updated);
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) ProjectView.getInstance(project).refresh();
        }, project.getDisposed());
    }
    private synchronized void reconcile() {
        if(project.isDisposed())return;
        try {
            refresh();
            var s=FactorioSettings.get(project);
            String fingerprint=snapshot.toString()+s.serviceMode+s.dependencies+s.libraryIgnoreDir+s.libraryIgnoreGlobs+mods().stream().map(m->List.of(m.root(), dependencies(m), PathsAndMods.JSON.toJson(FactorioToolchain.forModule(project,module(m))))).toList();
            if(fingerprint.equals(previousFingerprint))return;
            for(String error:errors()) FactorioActions.report(project,error,true);
            var manager=FactorioServerManager.get(project);
            if(mods().isEmpty() || !FactorioSettings.servicesEnabled(project)) {
                manager.configure(List.of()); previousFingerprint=fingerprint; return;
            }
            manager.retain(mods());
            Definitions.generate(project,new EmptyProgressIndicator(),message->{});
            previousFingerprint=fingerprint;
        } catch(Exception error) {
            FactorioActions.reportAutomaticFailure(project, "Cannot configure Factorio modules: " + error.getMessage(), error);
        }
    }
    @Override public void dispose() {}
    public static final class Startup implements StartupActivity.DumbAware {
        @Override public void runActivity(Project project) { get(project).start(); }
    }
}
