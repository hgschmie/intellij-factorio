package de.softwareforge.factorio;

import com.intellij.ide.projectView.PresentationData;
import com.intellij.ide.projectView.ViewSettings;
import com.intellij.ide.projectView.impl.ProjectViewRenderer;
import com.intellij.ide.projectView.impl.nodes.PsiDirectoryNode;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.actionSystem.impl.PresentationFactory;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.actionSystem.impl.Utils;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.xmlb.XmlSerializer;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.Icon;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;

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
        initial.home = installation.resolve("local-home").toString();
        modRoot = Files.createDirectories(Path.of(initial.home, "mods", "existing-mod"));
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

    public void testDirectModBadgeUsesInheritedHome() throws Exception {
        var project = getProject();
        FactorioSettings.get(project).serviceMode = "DISABLED";
        Path source = Files.move(modRoot, modRoot.resolveSibling("imported-mod"));
        var builder = new FactorioImport.Builder();
        builder.setFileToImport(source.toString());
        var module = builder.commit(project, null, null, null).getFirst();
        FactorioModules.get(project).refresh();
        var root = ModuleRootManager.getInstance(module).getContentRoots()[0];
        assertModBadge(root, FactorioIcons.MOD_IN_FOLDER, "In mods folder", source);
        var context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
            .add(CommonDataKeys.VIRTUAL_FILE, root).build();
        if (ModLinkAction.supported()) assertLinkMenu(context, null);
        else assertNoLinkMenu(context);
    }

    public void testModContextActionsAndBadgesFollowTheModuleInstallation() throws Exception {
        if (!ModLinkAction.supported()) return;
        var project = getProject();
        FactorioSettings.get(project).serviceMode = "DISABLED";
        var builder = new FactorioImport.Builder();
        builder.setFileToImport(modRoot.toString());
        var module = builder.commit(project, null, null, null).getFirst();
        FactorioModuleSettings.get(module).installationId = beta.id;
        var registry = FactorioModules.get(project);
        registry.refresh();
        var root = ModuleRootManager.getInstance(module).getContentRoots()[0];
        var context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
            .add(CommonDataKeys.VIRTUAL_FILE, root).build();
        var moduleContext = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
            .add(LangDataKeys.MODULE_CONTEXT, module).build();
        var fileContext = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
            .add(CommonDataKeys.VIRTUAL_FILE, root.findChild("info.json")).add(LangDataKeys.MODULE, module).build();
        var actions = ActionManager.getInstance();
        var link = actions.getAction("SoftwareforgeFactorio.LinkMod");
        var unlink = actions.getAction("SoftwareforgeFactorio.UnlinkMod");
        assertNoLinkMenu(fileContext);
        assertNoLinkMenu(SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
            .add(CommonDataKeys.VIRTUAL_FILE_ARRAY, new VirtualFile[]{root, root.findChild("info.json")}).build());
        assertLinkMenu(context, link);
        assertLinkMenu(moduleContext, link);
        var entry = Path.of(beta.home, "mods", "imported-mod");
        assertModBadge(root, FactorioIcons.MOD_NOT_LINKED, "Not linked", entry);

        link.actionPerformed(menu(link, context));
        waitForLocation(root, ModLocation.State.LINKED);
        assertTrue(Files.isSymbolicLink(entry));
        assertTrue(Files.isSameFile(entry, modRoot));
        assertModBadge(root, FactorioIcons.MOD_LINKED, "Linked", entry);
        assertLinkMenu(context, unlink);
        assertLinkMenu(moduleContext, unlink);
        unlink.actionPerformed(menu(unlink, moduleContext));
        waitForLocation(root, ModLocation.State.EXTERNAL);
        assertFalse(Files.exists(entry, java.nio.file.LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.isRegularFile(modRoot.resolve("info.json")));
        assertModBadge(root, FactorioIcons.MOD_NOT_LINKED, "Not linked", entry);
        assertLinkMenu(context, link);

        Files.createDirectory(entry);
        assertLinkMenu(context, null);
        waitForLocation(root, ModLocation.State.OCCUPIED);
        assertModError(modPresentation(root), "Mod name already in use", entry);

        FactorioModuleSettings.get(module).installationId = "";
        registry.refresh();
        assertModError(modPresentation(root), "Folder name must match imported-mod in info.json", modRoot.resolveSibling("imported-mod"));
        assertLinkMenu(context, null);
    }

    public void testExternalModWithoutLinkSupportShowsTheLocationErrorOnHover() throws Exception {
        var mod = ModDiscovery.read("imported-mod", modRoot);
        var outside = ModLocation.inspect(mod, Path.of(beta.home, "mods"));
        var data = new PresentationData();
        data.setPresentableText(mod.name());
        ModLocationDecorator.decorateLocation(data, outside, false);
        assertModError(data, "Outside the mods folder", outside.entry());
        assertEquals(mod.name(), data.getPresentableText());
        assertTrue(data.getColoredText().isEmpty());

        var invalid = ModLocation.inspect(mod, modRoot.resolve("mods"));
        ModLocationDecorator.decorateLocation(data, invalid, true);
        assertModError(data, "Invalid Factorio home", invalid.entry());
        assertTrue(data.getColoredText().isEmpty());
    }

    public void testLaunchHonorsRunConfigBeforeInstallationDefaults() throws Exception {
        var installation = FactorioToolchain.forProject(getProject());
        Path config = Files.createDirectories(installation.homeDirectory().resolve("config")).resolve("config.ini");
        Files.createFile(config);
        var launch = new java.util.HashMap<String, Object>();
        for (var args : java.util.List.of(
                java.util.List.of("--config", "test profile/config.ini"),
                java.util.List.of("--disable-audio", "--config=test.ini"),
                java.util.List.of("-c", "own.ini"),
                java.util.List.of("-c=own.ini", "--mod-directory", "test mods"),
                java.util.List.of("--config=test.ini", "--mod-directory", "other mods"))) {
            launch.put("factorioArgs", args);
            FactorioDebug.applyHome(launch, installation);
            assertEquals(args, launch.get("factorioArgs"));
        }
        launch.put("factorioArgs", java.util.List.of("--mod-directory=custom"));
        FactorioDebug.applyHome(launch, installation);
        assertEquals(java.util.List.of("--mod-directory=custom", "--config", config.toString()), launch.get("factorioArgs"));
    }

    public void testLaunchUsesTheDetectedPortableModsDirectory() throws Exception {
        var portable = modRoot.getParent().getParent();
        Files.writeString(portable.resolve("config-path.cfg"), "use-system-read-write-data-directories=false");
        var settings = new FactorioToolchain.Paths();
        settings.factorio = portable.resolve("bin/x64/factorio").toString();
        var launch = new java.util.HashMap<String, Object>();
        FactorioDebug.applyHome(launch, settings);
        assertEquals(java.util.List.of("--mod-directory", portable.resolve("mods").toString()), launch.get("factorioArgs"));
    }

    private static void assertLinkMenu(DataContext context, AnAction enabledAction) {
        var actions = ActionManager.getInstance();
        var group = actions.getAction("SoftwareforgeFactorio.ModLinks");
        var link = actions.getAction("SoftwareforgeFactorio.LinkMod");
        var unlink = actions.getAction("SoftwareforgeFactorio.UnlinkMod");
        // Surround the section so IntelliJ keeps both separators during menu expansion.
        var before = DumbAwareAction.create("Before", event -> {});
        var after = DumbAwareAction.create("After", event -> {});
        var presentations = new PresentationFactory();
        var items = Utils.expandActionGroup(new DefaultActionGroup(before, group, after), presentations,
            context, ActionPlaces.PROJECT_VIEW_POPUP, ActionUiKind.POPUP);
        assertEquals(items.toString(), 6, items.size());
        assertTrue(items.get(1) instanceof Separator);
        assertSame(link, items.get(2));
        assertSame(unlink, items.get(3));
        assertTrue(items.get(4) instanceof Separator);
        assertEquals(enabledAction == link, presentations.getPresentation(link).isEnabled());
        assertEquals(enabledAction == unlink, presentations.getPresentation(unlink).isEnabled());
    }

    private static void assertNoLinkMenu(DataContext context) {
        var actions = ActionManager.getInstance();
        assertFalse(menu(actions.getAction("SoftwareforgeFactorio.ModLinks"), context).getPresentation().isVisible());
        assertFalse(menu(actions.getAction("SoftwareforgeFactorio.LinkMod"), context).getPresentation().isVisible());
        assertFalse(menu(actions.getAction("SoftwareforgeFactorio.UnlinkMod"), context).getPresentation().isVisible());
    }

    private static AnActionEvent menu(AnAction action, DataContext context) {
        var event = AnActionEvent.createEvent(action, context, action.getTemplatePresentation().clone(),
            ActionPlaces.PROJECT_VIEW_POPUP, ActionUiKind.POPUP, null);
        action.update(event);
        return event;
    }

    private void waitForLocation(VirtualFile root, ModLocation.State expected) throws Exception {
        var registry = FactorioModules.get(getProject());
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (registry.location(null, root).state() != expected && System.nanoTime() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            Thread.sleep(20);
        }
        assertEquals(expected, registry.location(null, root).state());
    }

    private PresentationData modPresentation(VirtualFile root) {
        var directory = PsiManager.getInstance(getProject()).findDirectory(root);
        var node = new PsiDirectoryNode(getProject(), directory, ViewSettings.DEFAULT);
        node.update();
        var renderer = new ProjectViewRenderer();
        renderer.getTreeCellRendererComponent(new JTree(), new DefaultMutableTreeNode(node), false, false, false, 0, false);
        assertEquals(node.getPresentation().getTooltip(), renderer.getToolTipText());
        return node.getPresentation();
    }

    private void assertModBadge(VirtualFile root, Icon badge, String status, Path entry) {
        var data = modPresentation(root);
        assertSame(badge, data.getIcon(false));
        assertEquals(status + " — " + entry, data.getTooltip());
        assertTrue(data.getPresentableText().contains(root.getName()));
        assertFalse(data.getColoredText().stream().anyMatch(part -> part.getText().trim().equalsIgnoreCase(status)));
    }

    private void assertModError(PresentationData data, String reason, Path entry) {
        assertSame(FactorioIcons.MOD_LOCATION_ERROR, data.getIcon(false));
        assertEquals(reason + ". Factorio expects " + entry, data.getTooltip());
        assertFalse(data.getColoredText().stream().anyMatch(part -> part.getText().contains(reason)));
    }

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
