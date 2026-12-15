package de.softwareforge.factorio;

import com.intellij.openapi.project.ProjectManager;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.util.xmlb.XmlSerializer;
import java.nio.file.Files;
import java.nio.file.Path;

public class FactorioToolchainInheritanceTest extends HeavyPlatformTestCase {
    public void testImportUsesLiveDefaultsAndRetainsOnlyExplicitOverrides() throws Exception {
        var project = getProject();
        var defaults = FactorioToolchain.get();
        var saved = defaults.getState();
        var template = FactorioSettings.get(ProjectManager.getInstance().getDefaultProject());
        var savedTemplate = new FactorioToolchain.Paths();
        template.copyTo(savedTemplate);
        try {
            var projectSettings = FactorioSettings.get(project);
            projectSettings.serviceMode = "DISABLED";
            Path root = Files.createDirectories(Toolkit.root(project).resolve("imported-mod"));
            Files.writeString(root.resolve("info.json"), "{\"name\":\"imported-mod\",\"version\":\"0.1.0\",\"factorio_version\":\"2.1\"}");
            var initial = new FactorioToolchain.Paths();
            initial.apiDocs = root.resolve("docs-before").toString();
            initial.factorio = root.resolve("factorio-before").toString();
            var welcome = new FactorioConfigurable(ProjectManager.getInstance().getDefaultProject());
            var panel = welcome.createComponent();
            FactorioUiTest.field(panel, "API docs:").setText(initial.apiDocs);
            FactorioUiTest.field(panel, "Factorio:").setText(initial.factorio);
            welcome.apply();

            var builder = new FactorioImport.Builder();
            builder.setFileToImport(root.toString());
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
            updated.apiDocs = root.resolve("docs-after").toString();
            updated.factorio = root.resolve("factorio-after").toString();
            updated.node = "updated-node";
            defaults.applyDefaults(updated);
            assertEquals(Path.of(updated.apiDocs), FactorioToolchain.forProject(project).apiDocsDirectory());
            assertEquals(updated.node, Toolkit.command(project, "--version").getFirst());
            assertEquals(updated.factorio, FactorioDebug.executable(run.getOptions(), project));

            projectSettings.apiDocs = root.resolve("explicit-docs").toString();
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
        } finally {
            defaults.loadState(saved);
            savedTemplate.copyTo(template);
        }
    }
}
