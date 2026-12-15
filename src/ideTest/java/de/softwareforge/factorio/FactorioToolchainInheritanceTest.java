package de.softwareforge.factorio;

import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.util.xmlb.XmlSerializer;
import java.nio.file.Files;
import java.nio.file.Path;

public class FactorioToolchainInheritanceTest extends HeavyPlatformTestCase {
    private final FactorioToolchain.Paths initial = new FactorioToolchain.Paths();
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
        var welcome = new FactorioConfigurable(projects.getDefaultProject());
        var panel = welcome.createComponent();
        FactorioUiTest.field(panel, "API docs:").setText(initial.apiDocs);
        FactorioUiTest.field(panel, "Factorio:").setText(initial.factorio);
        welcome.apply();
        super.setUpProject();
    }

    @Override protected void setUpModule() {
        // The first module is the one imported from existing sources.
    }

    @Override protected boolean isCreateDirectoryBasedProject() { return true; }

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
        assertEquals(initial.factorio, FactorioDebug.executable(run.getOptions(), project));

        var updated = new FactorioToolchain.Paths();
        updated.apiDocs = modRoot.resolve("docs-after").toString();
        updated.factorio = modRoot.resolve("factorio-after").toString();
        updated.node = "updated-node";
        FactorioToolchain.get().applyDefaults(updated);
        assertEquals(Path.of(updated.apiDocs), FactorioToolchain.forProject(project).apiDocsDirectory());
        assertEquals(updated.node, Toolkit.command(project, "--version").getFirst());
        assertEquals(updated.factorio, FactorioDebug.executable(run.getOptions(), project));

        projectSettings.apiDocs = modRoot.resolve("explicit-docs").toString();
        run.setCommand("explicit-factorio");
        assertEquals(Path.of(projectSettings.apiDocs), FactorioToolchain.forProject(project).apiDocsDirectory());
        assertEquals("explicit-factorio", FactorioDebug.executable(run.getOptions(), project));
        var restored = XmlSerializer.deserialize(XmlSerializer.serialize(projectSettings), FactorioSettings.Data.class);
        assertEquals(projectSettings.apiDocs, restored.apiDocs);
        assertEquals("", restored.factorio);
        projectSettings.apiDocs = "";
        run.setCommand("");
        assertEquals(Path.of(updated.apiDocs), FactorioToolchain.forProject(project).apiDocsDirectory());
        assertEquals(updated.factorio, FactorioDebug.executable(run.getOptions(), project));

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
