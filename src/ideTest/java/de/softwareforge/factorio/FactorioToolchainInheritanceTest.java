package de.softwareforge.factorio;

import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.util.xmlb.XmlSerializer;
import java.nio.file.Files;
import java.nio.file.Path;

public class FactorioToolchainInheritanceTest extends HeavyPlatformTestCase {
    private final FactorioInstallation initial = FactorioInstallation.create("Stable", "");
    private final FactorioInstallation beta = FactorioInstallation.create("Beta", "");
    private Path modRoot;

    @Override protected void setUpProject() throws Exception {
        var projects = ProjectManager.getInstance();
        assertEquals(0, projects.getOpenProjects().length);
        var defaults = FactorioToolchain.get();
        var saved = defaults.getState();
        var template = FactorioSettings.get(projects.getDefaultProject());
        var savedTemplate = new FactorioToolchain.Paths();
        template.copyTo(savedTemplate);
        Disposer.register(getTestRootDisposable(), () -> {
            defaults.loadState(saved);
            savedTemplate.copyTo(template);
        });

        Path installation = Files.createTempDirectory(Files.createDirectories(Path.of(System.getProperty("factorio.test.work"))), "factorio-install-");
        modRoot = Files.createDirectory(installation.resolve("existing-mod"));
        Files.writeString(modRoot.resolve("info.json"), "{\"name\":\"imported-mod\",\"version\":\"0.1.0\",\"factorio_version\":\"2.1\"}");
        initial.apiDocs = installation.resolve("custom-docs").toString();
        initial.factorio = installation.resolve("bin/x64/factorio.exe").toString();
        beta.factorio = installation.resolve("beta/bin/x64/factorio.exe").toString();
        beta.home = installation.resolve("beta-user").toString();
        beta.data = installation.resolve("external-data").toString();
        var catalog = new FactorioToolchain.Catalog();
        catalog.installations.add(initial);
        catalog.installations.add(beta);
        catalog.installationId = beta.id;
        defaults.loadState(XmlSerializer.deserialize(XmlSerializer.serialize(catalog), FactorioToolchain.Catalog.class));
        var welcome = new FactorioConfigurable(projects.getDefaultProject());
        var panel = welcome.createComponent();
        for (var label : FactorioUiTest.children(panel, javax.swing.JLabel.class))
            if (label.getText().equals("Installation:"))
                ((javax.swing.JComboBox<?>)label.getLabelFor()).setSelectedIndex(0);
        assertTrue(welcome.isModified());
        welcome.apply();
        super.setUpProject();
    }

    @Override protected void setUpModule() {
        // The first module is the one imported from existing sources.
    }

    @Override protected boolean isCreateDirectoryBasedProject() { return true; }

    public void testLegacyPathsBecomeNamedInstallations() {
        var old = new FactorioToolchain.Catalog();
        old.node = "global-node";
        old.cli = "global-cli";
        old.commandPath = "global-path";
        old.factorio = modRoot.resolve("old/bin/x64/factorio").toString();
        old.apiDocs = modRoot.resolve("old-api").toString();
        var tools = FactorioToolchain.get();
        tools.loadState(old);
        var project = FactorioSettings.get(getProject());
        project.apiDocs = modRoot.resolve("project-api").toString();
        project.cli = "obsolete-project-cli";
        var resolved = FactorioToolchain.forProject(getProject());
        assertEquals(old.node, resolved.node);
        assertEquals("global-cli", resolved.cli);
        assertEquals("global-path", resolved.commandPath);
        assertEquals(modRoot.resolve("old/bin/x64/factorio").toString(), resolved.factorio);
        assertEquals(modRoot.resolve("project-api"), resolved.apiDocsDirectory());
        assertEquals("", project.apiDocs);
        var settings = tools.settings(getProject());
        int count = settings.installations.size();
        assertNotNull(settings.find(project.installationId));
        assertEquals(count, tools.settings(getProject()).installations.size());
        project.installationId = "";
        assertEquals(modRoot.resolve("old-api"), FactorioToolchain.forProject(getProject()).apiDocsDirectory());
    }

    public void testImportUsesLiveDefaultsAndRetainsOnlyExplicitOverrides() throws Exception {
        var project = getProject();
        assertEquals(0, ModuleManager.getInstance(project).getModules().length);
        var projectSettings = FactorioSettings.get(project);
        projectSettings.serviceMode = "DISABLED";

        var builder = new FactorioImport.Builder();
        builder.setFileToImport(modRoot.toString());
        var imported = builder.commit(project, null, null, null);
        assertEquals(1, imported.size());
        var registry = FactorioModules.get(project);
        registry.refresh();
        var mod = registry.mods().stream().filter(m -> m.name().equals("imported-mod")).findFirst().orElseThrow();
        assertEquals(Path.of(initial.apiDocs), FactorioToolchain.forProject(project).apiDocsDirectory());
        assertEquals("", projectSettings.apiDocs);
        var run = new FactorioDebug.Configuration(project, new FactorioDebug.Factory(new FactorioDebug.Type()), "Imported mod");
        var module = imported.getFirst();
        var options = run.getOptions();
        assertEquals(initial.factorio, FactorioDebug.launchPaths(options, project, mod.module()).factorio);
        var updated = FactorioToolchain.get().settings(project).snapshot();
        updated.installationId = beta.id;
        updated.node = "updated-node";
        FactorioToolchain.get().applyDefaults(updated);
        projectSettings.node = "obsolete project node";
        assertEquals(updated.node, Toolkit.command(project, "--version").getFirst());
        assertEquals(beta.factorio, FactorioDebug.launchPaths(options, project, mod.module()).factorio);
        projectSettings.installationId = initial.id;
        assertEquals(initial.factorio, FactorioToolchain.forModule(project, module).factorio);
        FactorioModuleSettings.get(module).installationId = beta.id;
        var selected = FactorioDebug.launchPaths(options, project, mod.module());
        assertEquals(beta.factorio, selected.factorio);
        assertEquals(Path.of(beta.home), selected.homeDirectory());
        Path cfg = Files.createDirectories(Path.of(beta.home, "config")).resolve("config.ini");
        Files.createFile(cfg);
        var launch = new java.util.HashMap<String, Object>();
        FactorioDebug.applyHome(launch, selected);
        assertEquals(java.util.List.of("--mod-directory", Path.of(beta.home, "mods").toString(), "--config", cfg.toString()),
            launch.get("factorioArgs"));
        launch.put("factorioArgs", java.util.List.of("--mod-directory=custom", "--config", "own.ini"));
        FactorioDebug.applyHome(launch, selected);
        assertEquals(java.util.List.of("--mod-directory=custom", "--config", "own.ini"), launch.get("factorioArgs"));
        assertEquals(Path.of(beta.data), selected.dataDirectory());
        assertEquals(initial.factorio, FactorioToolchain.forProject(project).factorio);
        var restored = XmlSerializer.deserialize(XmlSerializer.serialize(FactorioModuleSettings.get(module)), FactorioModuleSettings.Data.class);
        assertEquals(beta.id, restored.installationId);
        FactorioModuleSettings.get(module).installationId = "";
        assertEquals(initial.factorio, FactorioDebug.launchPaths(options, project, mod.module()).factorio);
        projectSettings.installationId = "";
        assertEquals(beta.factorio, FactorioDebug.launchPaths(options, project, mod.module()).factorio);
        run.setCommand("explicit-factorio");
        assertEquals("explicit-factorio", FactorioDebug.launchPaths(options, project, mod.module()).factorio);

        projectSettings.dependencies = "shared-mod";
        projectSettings.packageConfig = "shared-config";
        var moduleSettings = FactorioModuleSettings.get(imported.getFirst());
        moduleSettings.overridePackageConfig = true;
        moduleSettings.packageConfig = "custom-config";
        assertEquals("shared-mod", registry.dependencies(mod));
        assertEquals("custom-config", registry.packageConfig(mod));
        projectSettings.dependencies = "new-shared-mod";
        moduleSettings.overridePackageConfig = false;
        assertEquals("new-shared-mod", registry.dependencies(mod));
        assertEquals("shared-config", registry.packageConfig(mod));
    }
}
