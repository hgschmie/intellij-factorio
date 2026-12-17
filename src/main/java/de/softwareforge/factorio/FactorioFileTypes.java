package de.softwareforge.factorio;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.impl.FileTypeOverrider;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent;
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent;
import com.intellij.util.FileContentUtilCore;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Recognizes mod resources from existing project snapshots without starting services or parsing metadata. */
public final class FactorioFileTypes implements FileTypeOverrider {
    // A VirtualFile keeps its identity when a parent moves. Remember the recognized location, or empty for plain files.
    private static final Map<VirtualFile, Optional<Resource>> classified = Collections.synchronizedMap(new WeakHashMap<>());

    // FMTK watches **/locale/*/*.cfg, including scenarios and campaigns. Only a mod root owns a changelog.
    record Resource(Path directory, boolean locale) {
        boolean belongsTo(Path root) {
            return locale ? directory.startsWith(root) : directory.equals(root);
        }
    }

    @Override public @Nullable FileType getOverriddenFileType(@NotNull VirtualFile file) {
        Resource resource = candidate(file);
        if (resource == null) return null;
        var classification = Optional.of(resource).filter(FactorioFileTypes::recognized);
        // A lookup can see the new roots before the open editor has been reparsed.
        classified.putIfAbsent(file, classification);
        if (classification.isEmpty()) return null;
        return resource.locale() ? FactorioLocaleFileType.INSTANCE : FactorioChangelogFileType.INSTANCE;
    }

    private static boolean recognized(Resource resource) {
        var projects = ProjectManager.getInstanceIfCreated();
        if (projects == null) return false;
        for (var project : projects.getOpenProjects()) {
            if (project.isDisposed()) continue;
            var modules = project.getServiceIfCreated(FactorioModules.class);
            var servers = project.getServiceIfCreated(FactorioServerManager.class);
            if ((modules != null && modules.mods().stream().anyMatch(mod -> resource.belongsTo(mod.root())))
                    || (servers != null && servers.recognizes(resource))) return true;
        }
        return false;
    }

    // A plain .cfg can enter a locale folder without any change to the mod roots.
    static void beforePathsChange(Project project, List<? extends VFileEvent> events) {
        var moved = new HashSet<VirtualFile>();
        for (var event : events) {
            if (event instanceof VFileMoveEvent || event instanceof VFilePropertyChangeEvent change && change.isRename()) {
                var path = event.getFile();
                if (path.isDirectory() || resourceName(path.getName())) moved.add(path);
            }
        }
        if (moved.isEmpty()) return;
        var previous = new HashMap<VirtualFile, Optional<Resource>>();
        for (var editor : EditorFactory.getInstance().getEditorList()) {
            if (editor.getProject() != project) continue;
            var file = editor.getVirtualFile();
            if (file == null || !resourceName(file.getName())) continue;
            for (var path = file; path != null; path = path.getParent()) {
                if (moved.contains(path)) {
                    previous.put(file, classification(file));
                    break;
                }
            }
        }
        if (!previous.isEmpty()) ApplicationManager.getApplication().invokeLater(() -> reparseChanged(previous));
    }

    // VirtualFile caches the result even when the file was opened before module discovery.
    static void rootsChanged() {
        if (classified.isEmpty()) return;
        ApplicationManager.getApplication().invokeLater(() -> {
            Map<VirtualFile, Optional<Resource>> previous;
            synchronized (classified) { previous = Map.copyOf(classified); }
            reparseChanged(previous);
        });
    }

    private static void reparseChanged(Map<VirtualFile, Optional<Resource>> previous) {
        var changed = new ArrayList<VirtualFile>();
        previous.forEach((file, before) -> {
            if (file.isValid() && !classification(file).equals(before)) changed.add(file);
        });
        if (changed.isEmpty()) return;
        changed.forEach(classified::remove);
        FileContentUtilCore.reparseFiles(changed);
    }

    private static Optional<Resource> classification(VirtualFile file) {
        return Optional.ofNullable(candidate(file)).filter(FactorioFileTypes::recognized);
    }

    private static boolean resourceName(String name) {
        return name.endsWith(".cfg") || name.equals("changelog.txt");
    }

    static @Nullable Resource candidate(VirtualFile file) {
        if (!file.isValid()) return null;
        String name = file.getName();
        if (!resourceName(name)) return null;
        if (!file.isInLocalFileSystem() || file.isDirectory()) return null;
        VirtualFile directory = file.getParent();
        boolean isLocale = name.endsWith(".cfg");
        if (isLocale) {
            var locale = directory == null ? null : directory.getParent();
            if (locale == null || !"locale".equals(locale.getName())) return null;
            directory = locale.getParent();
        }
        String path = directory == null ? null : directory.getCanonicalPath();
        return path == null ? null : new Resource(Path.of(path), isLocale);
    }
}
