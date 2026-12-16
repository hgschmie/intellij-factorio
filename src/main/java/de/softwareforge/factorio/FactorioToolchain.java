package de.softwareforge.factorio;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.*;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import java.nio.file.*;
import java.util.*;

@Service(Service.Level.APP)
@State(name = "FactorioToolchain", storages = @Storage(value = "factorioToolchain.xml", roamingType = RoamingType.DISABLED))
public final class FactorioToolchain implements PersistentStateComponent<FactorioToolchain.Catalog> {
    public static class Paths {
        public String node = "", cli = "", commandPath = "";
        public String factorio = "", apiDocs = "", data = "", home = "", installationId = "";

        void copyTo(Paths target) {
            target.node = node;
            target.cli = cli;
            target.commandPath = commandPath;
            target.factorio = factorio;
            target.apiDocs = apiDocs;
            target.data = data;
            target.home = home;
            target.installationId = installationId;
        }

        Path apiDocsDirectory() {
            return apiDocs.isBlank() ? FactorioInstallation.root(factorio).resolve("doc-html") : Path.of(apiDocs);
        }

        Path dataDirectory() {
            return data.isBlank() ? FactorioInstallation.root(factorio).resolve("data") : Path.of(data);
        }

        Path homeDirectory() {
            return home.isBlank() ? FactorioInstallation.defaultHome(factorio) : Path.of(home);
        }

        Path modsDirectory() {
            return homeDirectory().resolve("mods");
        }
    }

    public static final class Catalog extends Paths {
        public List<FactorioInstallation> installations = new ArrayList<>();

        FactorioInstallation find(String id) {
            return installations.stream().filter(i -> i.id.equals(id)).findFirst().orElse(null);
        }

        Catalog snapshot() {
            var result = new Catalog();
            copyTo(result);
            // Editors replace entries on acceptance, so sharing unedited entries is safe.
            result.installations.addAll(installations);
            return result;
        }

        Paths resolve(FactorioInstallation installation) {
            var result = new Paths();
            copyTo(result);
            result.installationId = installation.id;
            result.factorio = installation.factorio;
            result.apiDocs = installation.apiDocs;
            result.data = installation.data;
            result.home = installation.home;
            return result;
        }
    }

    private Catalog defaults;
    static FactorioToolchain get() {
        return ApplicationManager.getApplication().getService(FactorioToolchain.class);
    }

    @Override public synchronized Catalog getState() { return defaults; }
    @Override public synchronized void loadState(Catalog state) { defaults = state; }

    private synchronized Catalog catalog() {
        if (defaults == null) {
            defaults = new Catalog();
            var legacy = FactorioSettings.get(ProjectManager.getInstance().getDefaultProject());
            legacy.copyTo(defaults);
            new Paths().copyTo(legacy);
        }
        if (defaults.installations.isEmpty()) {
            defaults.installations.addAll(FactorioInstallation.discover());
            if (!defaults.factorio.isBlank() || !defaults.apiDocs.isBlank()) {
                var migrated = legacyInstallation(defaults, "Configured Factorio");
                defaults.installationId = migrated.id;
                defaults.factorio = defaults.apiDocs = "";
            }
            if (defaults.installations.isEmpty()) defaults.installations.add(FactorioInstallation.create("Factorio", "factorio"));
        }
        if (defaults.find(defaults.installationId) == null) defaults.installationId = defaults.installations.getFirst().id;
        return defaults;
    }

    private FactorioInstallation legacyInstallation(Paths old, String name) {
        String binary = old.factorio;
        if (binary.isBlank()) binary = defaults.installations.isEmpty() ? "factorio" : defaults.installations.getFirst().factorio;
        String path = binary;
        for (var item : defaults.installations)
            if (item.factorio.equals(path) && item.apiDocs.equals(old.apiDocs)) return item;
        var migrated = FactorioInstallation.create(name, binary);
        migrated.apiDocs = old.apiDocs;
        defaults.installations.add(migrated);
        return migrated;
    }

    synchronized Catalog settings(Project project) {
        var catalog = catalog();
        if (project != null && !project.isDefault()) {
            var old = FactorioSettings.get(project);
            if (!old.factorio.isBlank() || !old.apiDocs.isBlank()) {
                var effective = catalog.resolve(catalog.find(catalog.installationId));
                if (!old.factorio.isBlank()) effective.factorio = old.factorio;
                if (!old.apiDocs.isBlank()) effective.apiDocs = old.apiDocs;
                old.installationId = legacyInstallation(effective, project.getName() + " Factorio").id;
                old.factorio = old.apiDocs = "";
            }
        }
        return catalog;
    }

    static Paths forProject(Project project) { return forModule(project, null); }

    static Paths forModule(Project project, Module module) {
        var service = get();
        synchronized (service) {
            var catalog = service.settings(project);
            var selected = module == null ? null : catalog.find(FactorioModuleSettings.get(module).installationId);
            if (selected == null && project != null && !project.isDefault())
                selected = catalog.find(FactorioSettings.get(project).installationId);
            if (selected == null) selected = catalog.find(catalog.installationId);
            var result = catalog.resolve(selected);
            if (result.node.isBlank()) result.node = detectedNode();
            return result;
        }
    }

    static String detectedNode() {
        for (String path : List.of("/opt/homebrew/bin/node", "/usr/local/bin/node"))
            if (Files.isExecutable(Path.of(path))) return path;
        return "node";
    }

    void applyDefaults(Catalog values) {
        loadState(values.snapshot());
        for (Project open : ProjectManager.getInstance().getOpenProjects())
            if (!open.isDisposed()) FactorioModules.get(open).schedule();
    }
}
