package de.softwareforge.factorio;

import com.cppcxy.ide.lsp.EmmyLuaServerRouting;
import com.google.gson.JsonObject;
import com.intellij.analysis.problemsView.toolWindow.ProblemsView;
import com.intellij.analysis.problemsView.toolWindow.ProblemsViewState;
import com.intellij.notification.Notification;
import com.intellij.notification.Notifications;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.fileEditor.impl.text.TextEditorProvider;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.RegisterToolWindowTask;
import com.intellij.openapi.wm.ToolWindowId;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.PsiManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.ThrowableRunnable;
import com.redhat.devtools.lsp4ij.*;
import org.eclipse.lsp4j.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/** Exercises the registered definitions, real child processes, and workspace boundaries. */
public class PerModServersTest extends HeavyPlatformTestCase {
    private Path temporary;
    private FactorioToolchain.Catalog savedTools;
    @Override protected void setUp() throws Exception {
        super.setUp();
        temporary=Files.createTempDirectory(Files.createDirectories(Path.of(System.getProperty("factorio.test.work"))),"server-manager-");
        Files.createDirectories(Toolkit.root(getProject()));
        var settings=FactorioSettings.get(getProject());
        settings.serviceMode="DISABLED";
        savedTools = FactorioToolchain.get().getState();
        var tools = new FactorioToolchain.Catalog();
        tools.cli = System.getProperty("factorio.test.toolkitCli");
        Path docs = Path.of(System.getProperty("factorio.test.apiDocs"));
        var installation = FactorioInstallation.create("Test game", docs.getParent().resolve("bin/x64/factorio").toString());
        tools.installations.add(installation);
        FactorioToolchain.get().loadState(tools);
    }
    @Override protected void tearDown() throws Exception {
        try { FactorioServerManager.get(getProject()).configure(List.of()); }
        finally { FactorioToolchain.get().loadState(savedTools); super.tearDown(); }
    }
    private Path mod(String name,String member) throws Exception {
        Path root=Files.createDirectories(temporary.resolve(name));
        Files.writeString(root.resolve("info.json"),"{\"name\":\""+name+"\",\"version\":\"0.1.0\",\"factorio_version\":\"2.1\"}");
        Files.writeString(root.resolve("init.lua"),"---@class "+name+".State\n---@field "+member+" string\nThis = {}\n");
        Files.writeString(root.resolve("control.lua"),"local value = This."+member+"\nlocal key = 'same.key'\n");
        Files.createDirectories(root.resolve("locale/en"));
        Files.writeString(root.resolve("locale/en/test.cfg"),"[same]\nkey="+name+"\n");
        return root.toRealPath();
    }
    private void attach(List<Path> roots) {
        WriteAction.run(() -> {
            var modules=ModuleManager.getInstance(getProject());
            for(Path root:roots) {
                var module=modules.newModule(temporary.resolve(root.getFileName()+".iml"),"SOFTWAREFORGE_FACTORIO_MOD");
                ModuleRootModificationUtil.addContentRoot(module,root.toString());
            }
        });
        for(Path root:roots) file(root);
        FactorioModules.get(getProject()).refresh();
    }
    private ModLanguageScope scope(Path root,List<Path> dependencies) throws Exception {
        Path config=Files.createDirectories(temporary.resolve("config-"+root.getFileName()));
        var json=ModLanguageScope.configuration(root,List.of(),dependencies);
        return new ModLanguageScope(root,root.getFileName().toString(),config,List.of(),dependencies,json);
    }
    private <T> T await(CompletableFuture<T> future) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);
        while (!future.isDone() && System.nanoTime()<deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue(); Thread.sleep(20);
        }
        return future.get(1,TimeUnit.SECONDS);
    }
    private void eventually(BooleanSupplier condition) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);
        do {
            if (condition.getAsBoolean()) return;
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue(); Thread.sleep(100);
        } while (System.nanoTime()<deadline);
        fail("Timed out waiting for server state");
    }
    private LanguageServerItem server(String id) throws Exception {
        var result = new LanguageServerItem[1];
        eventually(() -> { try { result[0] = await(LanguageServerManager.getInstance(getProject()).getLanguageServer(id)); return result[0] != null; } catch (Exception e) { return false; } });
        return result[0];
    }
    private VirtualFile file(Path path) { return Objects.requireNonNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)); }
    private String definitions(LanguageServerItem item,Path file,int line,int column) throws Exception {
        var result=await(item.getServer().getTextDocumentService().definition(new DefinitionParams(new TextDocumentIdentifier(file.toUri().toString()),new Position(line,column))));
        return String.valueOf(result);
    }
    private String completions(LanguageServerItem item, Path path) throws Exception {
        return String.valueOf(await(item.getServer().getTextDocumentService().completion(new CompletionParams(new TextDocumentIdentifier(path.toUri().toString()),new Position(1,21)))));
    }
    private Path installTestGenerator() throws Exception {
        var tools = FactorioToolchain.get().settings(getProject());
        Path docs = Files.createDirectories(temporary.resolve("docs"));
        Files.writeString(docs.resolve("runtime-api.json"), "{\"application_version\":\"2.1.0\"}");
        Files.writeString(docs.resolve("prototype-api.json"), "{}");
        var installation = tools.installations.getFirst();
        installation.apiDocs = docs.toString();
        installation.data = temporary.resolve("data").toString();
        Path cli = temporary.resolve("generator.mjs");
        Files.writeString(cli, """
            import {mkdirSync, writeFileSync} from 'node:fs';
            const library = process.argv[3] + '/factorio/library';
            mkdirSync(library, {recursive:true});
            writeFileSync(library + '/defines.lua', '-- repaired');
            """);
        tools.cli = cli.toString();
        return cli;
    }

    private List<Notification> setupNotifications() {
        var errors = new CopyOnWriteArrayList<Notification>();
        getProject().getMessageBus().connect(getTestRootDisposable()).subscribe(Notifications.TOPIC,
            new Notifications() {
                @Override public void notify(Notification event) {
                    if ("Softwareforge Factorio".equals(event.getGroupId())) errors.add(event);
                }
            });
        return errors;
    }

    public void testSharedGeneratorFailureIsReportedOnceAndCanRecover() throws Exception {
        Path a = mod("alpha", "first"), b = mod("beta", "second");
        attach(List.of(a, b));
        var project = getProject();
        var modules = FactorioModules.get(project);
        var manager = FactorioServerManager.get(project);
        Path cli = installTestGenerator();
        Path attempts = temporary.resolve("attempts");
        Files.writeString(cli, """
            import {appendFileSync} from 'node:fs';
            appendFileSync(new URL('attempts', import.meta.url), 'called');
            console.error('broken generator');
            process.exit(9);
            """);
        var errors = setupNotifications();
        FactorioSettings.get(project).serviceMode = "ENABLED";
        try {
            await(CompletableFuture.runAsync(modules::reconcile));
            eventually(() -> errors.size() == 1);
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            assertNull(manager.luaServer(a.resolve("control.lua")));
            assertNull(manager.luaServer(b.resolve("control.lua")));
            assertTrue(EmmyLuaServerRouting.getOwnedRoots(project).isEmpty());
            var message = errors.getFirst().getContent();
            assertTrue(message, message.contains("alpha") && message.contains("beta"));
            Path cache = Definitions.cache(project);
            assertTrue(Files.readString(cache.resolve("logs/fde-automatic-setup.log")).contains("broken generator"));
            try (var children = Files.newDirectoryStream(cache, "api-staging-*")) {
                assertFalse(children.iterator().hasNext());
            }
            await(CompletableFuture.runAsync(modules::reconcile));
            assertEquals("called", Files.readString(attempts));
            assertEquals(1, errors.size());

            installTestGenerator();
            await(CompletableFuture.runAsync(modules::reconcile));
            eventually(() -> manager.luaServer(a.resolve("control.lua")) != null);
            assertNotNull(manager.luaServer(b.resolve("control.lua")));
            assertEquals(1, errors.size());
        } finally {
            errors.forEach(Notification::expire);
        }
    }

    public void testSupersededSetupStopsGeneratorAndAppliesNewSettings() throws Exception {
        Path a = mod("alpha", "first");
        attach(List.of(a));
        var project = getProject();
        var modules = FactorioModules.get(project);
        var manager = FactorioServerManager.get(project);
        Path cli = installTestGenerator();
        Path pid = temporary.resolve("pid");
        Files.writeString(cli, """
            import {writeFileSync} from 'node:fs';
            writeFileSync(new URL('pid', import.meta.url), String(process.pid));
            setInterval(() => {}, 1000);
            """);
        var errors = setupNotifications();
        FactorioSettings.get(project).serviceMode = "ENABLED";
        try {
            var first = CompletableFuture.runAsync(modules::reconcile);
            eventually(() -> Files.exists(pid));
            long generator = Long.parseLong(Files.readString(pid));
            installTestGenerator();
            await(CompletableFuture.runAsync(modules::reconcile));
            await(first);
            eventually(() -> !ProcessHandle.of(generator).map(ProcessHandle::isAlive).orElse(false));
            eventually(() -> LanguageServersRegistry.getInstance().getServerDefinition(
                manager.luaServer(a.resolve("control.lua"))) != null);
            try (var children = Files.newDirectoryStream(Definitions.cache(project), "api-staging-*")) {
                assertFalse(children.iterator().hasNext());
            }
            assertTrue(errors.isEmpty());
        } finally {
            errors.forEach(Notification::expire);
        }
    }

    public void testSharedMissingDocsListAllModsOnceAndLinkToTheLog() throws Exception {
        var roots = new ArrayList<Path>();
        for (int i = 1; i <= 6; i++) roots.add(mod("consumer" + i, "value"));
        attach(roots);
        var project = getProject();
        var tools = FactorioToolchain.get().settings(project);
        tools.installations.getFirst().apiDocs = temporary.resolve("missing").toString();
        var errors = setupNotifications();
        FactorioSettings.get(project).serviceMode = "ENABLED";
        try {
            await(CompletableFuture.runAsync(FactorioModules.get(project)::reconcile));
            eventually(() -> !errors.isEmpty());
            assertEquals(1, errors.size());
            var message = errors.getFirst().getContent();
            for (Path root : roots) assertTrue(message, message.contains(root.getFileName().toString()));
            assertTrue(message, message.contains("Missing runtime-api.json"));
            assertEquals(message.indexOf("Missing runtime-api.json"), message.lastIndexOf("Missing runtime-api.json"));
            assertEquals("Open latest log", errors.getFirst().getActions().getFirst().getTemplatePresentation().getText());
            assertEquals(message, Files.readString(Definitions.cache(project).resolve("logs/fde-automatic-setup.log")));
        } finally {
            errors.forEach(Notification::expire);
        }
    }

    private void writeDependencyZip(Path archive) throws Exception {
        try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(archive))) {
            out.putNextEntry(new java.util.zip.ZipEntry("helper/info.json"));
            out.write("{\"name\":\"helper\",\"factorio_version\":\"2.1\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.closeEntry();
        }
    }

    public void testRegenerationRepairsAnInterruptedLegacyExtractionAndApiCleanup() throws Exception {
        Path root = mod("alpha", "first");
        attach(List.of(root));
        var project = getProject();
        installTestGenerator();
        Path archive = temporary.resolve("dependency.zip");
        writeDependencyZip(archive);
        var hash = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(archive));
        Path cache = Definitions.cache(project);
        Path legacy = cache.resolve("dependencies").resolve(HexFormat.of().formatHex(hash, 0, 12));
        Files.createDirectories(legacy.resolve("partial"));
        FactorioSettings.get(project).dependencies = archive.toString();
        Runnable generate = () -> {
            try {
                Definitions.generate(project, new com.intellij.openapi.progress.EmptyProgressIndicator(), line -> {});
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        };
        await(CompletableFuture.runAsync(generate));
        assertTrue(Files.isRegularFile(legacy.resolve("helper/info.json")));
        assertFalse(Files.exists(legacy.resolve("partial")));
        Path config = cache.resolve("language-servers/" + ModLanguageScope.identity(Toolkit.root(project), root)
            + "/workspace/managed-emmy-config.json");
        var libraries = PathsAndMods.read(config).getAsJsonObject("workspace").getAsJsonArray("library");
        Path library = Path.of(libraries.get(0).getAsString());
        Path marker = library.getParent().getParent().resolve("complete");
        Files.delete(marker);
        Files.delete(library.resolve("defines.lua"));
        await(CompletableFuture.runAsync(generate));
        assertEquals("2.1.0", Files.readString(marker));
        assertEquals("-- repaired", Files.readString(library.resolve("defines.lua")));
    }

    public void testBrokenZipCanBeReplacedAndSharedByTwoMods() throws Exception {
        Path a = mod("alpha", "first"), b = mod("beta", "second");
        attach(List.of(a, b));
        var project = getProject();
        installTestGenerator();
        Path cache = Files.createDirectories(Definitions.cache(project));
        Path dependencies = cache.resolve("dependencies");
        if (!com.intellij.openapi.util.SystemInfo.isWindows) {
            Files.createSymbolicLink(dependencies, Files.createDirectory(temporary.resolve("extracted")));
        }
        Path archive = temporary.resolve("dependency.zip");
        Files.writeString(archive, "not an archive");
        var settings = FactorioSettings.get(project);
        settings.dependencies = archive.toString();
        settings.serviceMode = "ENABLED";
        var modules = FactorioModules.get(project);
        var errors = setupNotifications();
        try {
            await(CompletableFuture.runAsync(modules::reconcile));
            eventually(() -> !errors.isEmpty());
            assertTrue(errors.getFirst().getContent().contains("dependency.zip"));
            try (var children = Files.list(dependencies)) {
                assertFalse(children.anyMatch(Files::isDirectory));
            }
            writeDependencyZip(archive);
            await(CompletableFuture.runAsync(modules::reconcile));
            var manager = FactorioServerManager.get(project);
            eventually(() -> manager.luaServer(a.resolve("control.lua")) != null);
            assertNotNull(manager.luaServer(b.resolve("control.lua")));
            assertEquals(1, errors.size());
            Path extraction;
            try (var entries = Files.list(dependencies)) {
                var dirs = entries.filter(Files::isDirectory).toList();
                assertEquals(1, dirs.size());
                extraction = dirs.getFirst();
            }
            Path config = cache.resolve("language-servers/" + ModLanguageScope.identity(Toolkit.root(project), a)
                + "/workspace/managed-emmy-config.json");
            var packages = PathsAndMods.read(config).getAsJsonObject("workspace").getAsJsonArray("packages");
            Path helper = extraction.resolve("helper").toRealPath();
            assertEquals(helper.toString(), packages.get(1).getAsString());
            assertEquals(manager.luaServer(a.resolve("control.lua")), manager.luaServer(helper.resolve("control.lua")));

            var servers = LanguageServersRegistry.getInstance();
            String id = manager.luaServer(a.resolve("control.lua"));
            var definition = servers.getServerDefinition(id);
            assertNotNull(definition);
            Files.writeString(archive, "in progress");
            await(CompletableFuture.runAsync(modules::reconcile));
            eventually(() -> errors.size() == 2);
            assertSame(definition, servers.getServerDefinition(id));

            settings.dependencies = temporary.resolve("different.zip").toString();
            await(CompletableFuture.runAsync(modules::reconcile));
            eventually(() -> errors.size() == 3);
            assertNull(manager.luaServer(a.resolve("control.lua")));
        } finally {
            errors.forEach(Notification::expire);
        }
    }

    public void testFailedSetupReleasesOnlyBrokenModsAndRetriesChangedInputs() throws Exception {
        Path broken = mod("alpha", "first"), healthy = mod("beta", "second");
        attach(List.of(broken, healthy));
        var project = getProject();
        var modules = FactorioModules.get(project);
        var tools = FactorioToolchain.get().settings(project);
        installTestGenerator();
        var missing = FactorioInstallation.create("Missing docs", temporary.resolve("missing/bin/x64/factorio").toString());
        tools.installations.add(missing);
        var overrides = FactorioModuleSettings.get(modules.module(modules.containing(broken)));
        overrides.installationId = missing.id;
        var errors = setupNotifications();
        var manager = FactorioServerManager.get(project);
        FactorioSettings.get(project).serviceMode = "ENABLED";
        try {
            await(CompletableFuture.runAsync(modules::reconcile));
            eventually(() -> !errors.isEmpty());
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            var brokenFile = file(broken.resolve("control.lua"));
            assertEquals("EmmyLua", EmmyLuaServerRouting.getServerId(project, brokenFile));
            assertFalse(EmmyLuaServerRouting.getOwnedRoots(project).contains(broken));
            assertTrue(errors.getFirst().getContent().contains("alpha"));
            var id = manager.luaServer(healthy.resolve("control.lua"));
            assertNotNull(LanguageServersRegistry.getInstance().getServerDefinition(id));
            var healthyServer = server(id);
            eventually(() -> {
                try { return definitions(healthyServer, healthy.resolve("control.lua"), 0, 20).contains("beta/init.lua"); }
                catch (Exception e) { return false; }
            });
            await(CompletableFuture.runAsync(modules::reconcile));
            assertEquals(1, errors.size());
            overrides.installationId = "";
            overrides.overrideDependencies = true;
            overrides.dependencies = temporary.resolve("missing-dep").toString();
            await(CompletableFuture.runAsync(modules::reconcile));
            eventually(() -> errors.size() == 2);
            assertTrue(errors.getLast().getContent().contains("missing-dep"));
            assertNull(manager.luaServer(broken.resolve("control.lua")));
            mod("missing-dep", "helper");
            await(CompletableFuture.runAsync(modules::reconcile));
            eventually(() -> manager.luaServer(broken.resolve("control.lua")) != null);
            assertNotNull(LanguageServersRegistry.getInstance().getServerDefinition(manager.luaServer(broken.resolve("control.lua"))));
            assertSame(healthyServer.getServer(), server(id).getServer());
        } finally {
            errors.forEach(Notification::expire);
        }
    }

    public void testDefaultServerRespectsRootOwnershipAndRelease() throws Exception {
        // Keep LSP4IJ progress consumption asynchronous in the IDE test environment.
        String previous = System.getProperty("intellij.progress.task.ignoreHeadless");
        System.setProperty("intellij.progress.task.ignoreHeadless", "true");
        var manager = FactorioServerManager.get(getProject());
        try {
            Path parent = Toolkit.root(getProject()).toRealPath();
            Path owned = Files.move(mod("owned", "ownedValue"), parent.resolve("nested-mod"));
            Path external = mod("external", "externalValue");
            Path plain = parent.resolve("plain.lua");
            Files.writeString(parent.resolve("globals.lua"), "PlainOnlyMarker = {}\n");
            Files.writeString(owned.resolve("init.lua"), "OwnedOnlyMarker = {}\n");
            Files.writeString(owned.resolve("control.lua"), "local value = OwnedOnlyMarker\n");
            Files.writeString(plain, "local own = PlainOnlyMarker\nlocal foreign = OwnedOnlyMarker\nlocal ignored = VendorOnlyMarker\n");
            Files.writeString(Files.createDirectories(parent.resolve("vendor")).resolve("ignored.lua"), "VendorOnlyMarker = {}\n");
            // EmmyLua supports dotted as well as nested native configuration keys.
            Files.writeString(parent.resolve(".luarc.json"), "{\"workspace.ignoreDir\":[\"vendor\"]}");
            WriteAction.run(() -> ModuleRootModificationUtil.addContentRoot(getModule(), parent.toString()));
            attach(List.of(owned, external));
            for (int n=0;n<60;n++) { PlatformTestUtil.dispatchAllEventsInIdeEventQueue(); Thread.sleep(20); }
            FactorioSettings.get(getProject()).serviceMode = "ENABLED";
            // Ownership is reserved before definition generation has finished.
            assertTrue(EmmyLuaServerRouting.getOwnedRoots(getProject()).contains(owned));
            manager.configure(List.of(scope(owned,List.of()), scope(external,List.of())));
            var ownServer = server(manager.luaServer(owned.resolve("control.lua")));
            var plainServer = server("EmmyLua");
            var alive = plainServer.keepAlive();
            try {
                eventually(() -> { try { return definitions(plainServer,plain,0,16).contains("globals.lua"); } catch(Exception e) { return false; } });
                assertFalse("Nested owned module must not be indexed by the default server",
                    definitions(plainServer,plain,1,20).contains("init.lua"));
                assertFalse("Native exclusions must survive the ownership overlay",
                    definitions(plainServer,plain,2,20).contains("ignored.lua"));
                eventually(() -> { try { return definitions(ownServer,owned.resolve("control.lua"),0,20).contains("init.lua"); } catch(Exception e) { return false; } });
                // Saved updates underneath the broad parent must remain excluded too.
                WriteAction.run(() -> file(owned.resolve("init.lua")).setBinaryContent("OwnedOnlyMarker = { updated = true }\n".getBytes()));
                Thread.sleep(600);
                assertFalse(definitions(plainServer,plain,1,20).contains("init.lua"));
            } finally { alive.dispose(); }

            // An explicit dependency is intentional and still usable despite source ownership.
            var config = new JsonObject(); var ws = new JsonObject(); var libraries = new com.google.gson.JsonArray();
            libraries.add(owned.toString()); ws.add("library",libraries); config.add("workspace",ws);
            Path rc = parent.resolve(".luarc.json"); Files.writeString(rc,config.toString());
            EmmyLuaServerRouting.ownershipChanged(getProject());
            var importing = server("EmmyLua"); var importingAlive = importing.keepAlive();
            try {
                eventually(() -> { try { return definitions(importing,plain,1,20).contains("init.lua"); } catch(Exception e) { return false; } });
            } finally { importingAlive.dispose(); }
            Files.delete(rc);

            FactorioSettings.get(getProject()).serviceMode = "DISABLED";
            manager.configure(List.of());
            assertTrue(EmmyLuaServerRouting.getOwnedRoots(getProject()).isEmpty());
            assertEquals("EmmyLua",EmmyLuaServerRouting.getServerId(getProject(),file(owned.resolve("control.lua"))));
            var released = server("EmmyLua"); var releasedAlive = released.keepAlive();
            try {
                eventually(() -> { try { return definitions(released,plain,1,20).contains("init.lua"); } catch(Exception e) { return false; } });
            } finally { releasedAlive.dispose(); }
        } finally {
            LanguageServerManager.getInstance(getProject()).stop("EmmyLua",new LanguageServerManager.StopOptions().setWillDisable(false));
            if (previous == null) System.clearProperty("intellij.progress.task.ignoreHeadless");
            else System.setProperty("intellij.progress.task.ignoreHeadless", previous);
        }
    }

    public void testFormattingStaysWithinEachMod() throws Exception {
        Path a=mod("alpha","alphaValue"), b=mod("beta","betaValue");
        for(Path root:List.of(a,b)) {
            Files.writeString(root.resolve("format.lua"),"local  text = \"hello\"\n\n\nreturn   text\n");
            Files.writeString(root.resolve(".luafmt.toml"),"[output]\nquote_style = \"Single\"\n[layout]\nmax_blank_lines = 1\n");
        }
        attach(List.of(a,b));
        // Finish queued project/module startup while automatic services are disabled,
        // before installing the explicit test scopes below.
        for (int n=0;n<60;n++) { PlatformTestUtil.dispatchAllEventsInIdeEventQueue(); Thread.sleep(20); }
        FactorioSettings.get(getProject()).serviceMode="ENABLED";
        var manager=FactorioServerManager.get(getProject());
        manager.configure(List.of(scope(a,List.of()),scope(b,List.of())));
        var as=server(manager.luaServer(a.resolve("format.lua")));
        var al=as.keepAlive();
        var bs=server(manager.luaServer(b.resolve("format.lua")));
        var bl=bs.keepAlive();
        var editors=com.intellij.openapi.fileEditor.FileEditorManager.getInstance(getProject());
        try {
            for(Path root:List.of(a,b)) {
                var vf=file(root.resolve("format.lua"));
                var psi=Objects.requireNonNull(PsiManager.getInstance(getProject()).findFile(vf));
                var own=root.equals(a) ? as : bs;
                var other=root.equals(a) ? bs : as;
                assertTrue(own.getClientFeatures().getFormattingFeature().isEnabled(psi));
                assertFalse("Other mod must not format this file",other.getClientFeatures().getFormattingFeature().isEnabled(psi));
                await(LanguageServiceAccessor.getInstance(getProject()).getLanguageServers(psi,null,null));
                editors.openFile(vf,true);
                var document=Objects.requireNonNull(FileDocumentManager.getInstance().getDocument(vf));
                com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(), () -> {
                    com.intellij.psi.codeStyle.CodeStyleManager.getInstance(getProject()).reformat(psi);
                });
                eventually(() -> document.getText().contains("'hello'"));
                assertEquals("local text = 'hello'\n\nreturn text\n",document.getText());
                // A selection must use the same owner and leave the following line alone.
                com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(), () -> {
                    document.setText("local  text = \"range\"\nreturn   text\n");
                    com.intellij.psi.PsiDocumentManager.getInstance(getProject()).commitDocument(document);
                    com.intellij.psi.codeStyle.CodeStyleManager.getInstance(getProject()).reformatText(psi,0,document.getLineEndOffset(0));
                });
                eventually(() -> document.getText().equals("local text = 'range'\nreturn   text\n"));
                editors.closeFile(vf);
            }
        } finally {
            for (var opened : editors.getOpenFiles()) editors.closeFile(opened);
            al.dispose(); bl.dispose();
        }
    }

    public void testBackgroundRegistryLifecycleRunsOnEdt() throws Exception {
        Path root=mod("alpha","alphaValue");
        attach(List.of(root));
        FactorioSettings.get(getProject()).serviceMode="ENABLED";
        var manager=FactorioServerManager.get(getProject());
        var initial=scope(root,List.of());
        var callbacks=new java.util.concurrent.CopyOnWriteArrayList<Boolean>();
        var added=new java.util.concurrent.atomic.AtomicInteger();
        var removed=new java.util.concurrent.atomic.AtomicInteger();
        var listener=new com.redhat.devtools.lsp4ij.server.definition.LanguageServerDefinitionListener() {
            @Override public void handleChanged(LanguageServerChangedEvent event) {}
            @Override public void handleAdded(LanguageServerAddedEvent event) {
                callbacks.add(com.intellij.openapi.application.ApplicationManager.getApplication().isDispatchThread());
                added.addAndGet(event.serverDefinitions.size());
            }
            @Override public void handleRemoved(LanguageServerRemovedEvent event) {
                callbacks.add(com.intellij.openapi.application.ApplicationManager.getApplication().isDispatchThread());
                removed.addAndGet(event.serverDefinitions.size());
            }
        };
        var registry=LanguageServersRegistry.getInstance();
        registry.addLanguageServerDefinitionListener(listener);
        try {
            await(CompletableFuture.runAsync(() -> manager.configure(List.of(initial))));
            eventually(() -> added.get()==2);
            assertFalse("Background registration notified listeners off EDT",callbacks.contains(false));
            var replacement=new ModLanguageScope(root,"renamed",initial.workspace(),List.of(),List.of(),initial.config());
            await(CompletableFuture.runAsync(() -> manager.configure(List.of(replacement))));
            eventually(() -> added.get()==4 && removed.get()==2);
            await(CompletableFuture.runAsync(() -> manager.retain(List.of())));
            eventually(() -> removed.get()==4);
            manager.configure(List.of(initial));
            eventually(() -> added.get()==6);
            String id=manager.luaServer(root.resolve("control.lua"));
            CompletableFuture.runAsync(() -> {
                manager.configure(List.of(replacement)); // queued before disposal; must be ignored
                manager.dispose();
                manager.configure(List.of(initial)); // must not resurrect definitions
            }).get(5,TimeUnit.SECONDS);
            eventually(() -> removed.get()==6);
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            assertEquals(6,added.get());
            assertNull(registry.getServerDefinition(id));
            assertNull(registry.getServerDefinition(id.replace(".lua.",".locale.")));
            assertFalse("Registry notifications must all be on EDT: "+callbacks,callbacks.contains(false));
        } finally { registry.removeLanguageServerDefinitionListener(listener); }
    }

    public void testOpenResourcesFollowFileMovedIntoLocaleFolder() throws Exception {
        var root = mod("alpha", "value");
        var source = FactorioLocaleFileTypeTest.createFile(temporary.resolve("incoming/messages.cfg"), "[item]\nkey=Value\n");
        var incoming = source.getParent();
        var locale = file(root.resolve("locale/en"));
        checkLocalePathChange(root, source, () -> source.move(this, locale), () -> source.move(this, incoming));
    }

    public void testOpenResourcesFollowRenamedLocaleFolder() throws Exception {
        var root = mod("alpha", "value");
        var folder = root.resolve("scenarios/arena/locales");
        var source = FactorioLocaleFileTypeTest.createFile(folder.resolve("en/messages.cfg"), "[item]\nkey=Value\n");
        var directory = file(folder);
        checkLocalePathChange(root, source, () -> directory.rename(this, "locale"), () -> directory.rename(this, "locales"));
    }

    private void checkLocalePathChange(Path root, VirtualFile source,
                                       ThrowableRunnable<Exception> change, ThrowableRunnable<Exception> undo) throws Exception {
        attach(List.of(root));
        var modules = FactorioModules.get(getProject());
        modules.start();
        modules.reconcile();
        var mods = modules.mods();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        var tab = (TextEditor) TextEditorProvider.getInstance().createEditor(getProject(), source);
        try {
            eventually(tab::isEditorLoaded);
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            var editor = tab.getEditor();
            BooleanSupplier highlighted = () -> editor.getHighlighter().createIterator(0).getTokenType() == FactorioLocaleHighlighter.SECTION;
            assertSame(PlainTextFileType.INSTANCE, source.getFileType());
            assertFalse(highlighted.getAsBoolean());
            WriteAction.run(change);
            assertSame(FactorioLocaleFileType.INSTANCE, source.getFileType());
            eventually(highlighted);
            WriteAction.run(undo);
            assertSame(PlainTextFileType.INSTANCE, source.getFileType());
            eventually(() -> !highlighted.getAsBoolean());
            assertEquals(mods, modules.mods());
        } finally {
            com.intellij.openapi.util.Disposer.dispose(tab);
        }
    }

    public void testOpenResourcesFollowRenamedMod() throws Exception {
        checkOpenResourcesAfterRelocation(false);
    }

    public void testOpenResourcesFollowMovedMod() throws Exception {
        checkOpenResourcesAfterRelocation(true);
    }

    private void checkOpenResourcesAfterRelocation(boolean move) throws Exception {
        var path = mod("alpha", "value");
        var root = file(path);
        var destination = file(Files.createDirectories(temporary.resolve("elsewhere")));
        var locale = file(path.resolve("locale/en/test.cfg"));
        var changelog = FactorioLocaleFileTypeTest.createFile(path.resolve("changelog.txt"), "Version: 0.1.0\n");
        attach(List.of(path));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();

        var provider = TextEditorProvider.getInstance();
        var psi = PsiManager.getInstance(getProject());
        var editor = (TextEditor) provider.createEditor(getProject(), locale);
        var notes = provider.createEditor(getProject(), changelog);
        try {
            assertSame(FactorioChangelogFileType.LANGUAGE, psi.findFile(changelog).getLanguage());
            var text = editor.getEditor();
            eventually(() -> text.getHighlighter().createIterator(0).getTokenType() == FactorioLocaleHighlighter.SECTION);
            WriteAction.run(() -> {
                if (move) root.move(this, destination);
                else root.rename(this, "alpha_0.2.0");
            });
            // IntelliJ can reclassify open tabs before FDE discovers the new content root.
            com.intellij.util.FileContentUtilCore.reparseFiles(locale, changelog);
            assertSame(PlainTextFileType.INSTANCE, locale.getFileType());
            assertSame(PlainTextFileType.INSTANCE, changelog.getFileType());
            assertNotSame(FactorioChangelogFileType.LANGUAGE, psi.findFile(changelog).getLanguage());
            eventually(() -> text.getHighlighter().createIterator(0).getTokenType() != FactorioLocaleHighlighter.SECTION);
            var modules = FactorioModules.get(getProject());
            modules.refresh();
            assertEquals(root.toNioPath(), modules.mods().getFirst().root());
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            assertSame(FactorioLocaleFileType.INSTANCE, locale.getFileType());
            assertSame(FactorioChangelogFileType.LANGUAGE, psi.findFile(changelog).getLanguage());
            eventually(() -> text.getHighlighter().createIterator(0).getTokenType() == FactorioLocaleHighlighter.SECTION);
        } finally {
            com.intellij.openapi.util.Disposer.dispose(notes);
            com.intellij.openapi.util.Disposer.dispose(editor);
        }
    }

    public void testOpenResourcesRefreshDespiteLookupsDuringSetup() throws Exception {
        Path mod = mod("alpha", "value"), dep = mod("dependency", "helper");
        var data = Files.createDirectories(temporary.resolve("data"));
        var base = FactorioLocaleFileTypeTest.createFile(data.resolve("base/locale/en/base.cfg"), "[base]\nkey=Game\n");
        var locale = file(dep.resolve("locale/en/test.cfg"));
        var changelog = FactorioLocaleFileTypeTest.createFile(dep.resolve("changelog.txt"), "Version: 1.0.0\n");
        var scope = scope(mod, List.of(dep));
        var manager = FactorioServerManager.get(getProject());
        FactorioModules.get(getProject()).reconcile();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();

        // The test editor manager wraps bare editors without the normal highlighter change listener.
        var provider = TextEditorProvider.getInstance();
        var open = new HashMap<VirtualFile, TextEditor>();
        var types = FileTypeManager.getInstance();
        var psi = PsiManager.getInstance(getProject());
        try {
            for (var file : List.of(locale, base, changelog)) {
                assertSame(PlainTextFileType.INSTANCE, file.getFileType());
                open.put(file, (TextEditor) provider.createEditor(getProject(), file));
            }
            assertNotSame(FactorioChangelogFileType.LANGUAGE, psi.findFile(changelog).getLanguage());
            manager.configure(List.of(new ModLanguageScope(mod, scope.name(), scope.workspace(),
                List.of(data), scope.dependencies(), scope.config())));
            // A server can ask the registry for the new type before the queued editor refresh.
            assertSame(FactorioLocaleFileType.INSTANCE, types.getFileTypeByFile(locale));
            assertSame(FactorioLocaleFileType.INSTANCE, types.getFileTypeByFile(base));
            assertSame(FactorioChangelogFileType.INSTANCE, types.getFileTypeByFile(changelog));
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            assertSame(FactorioChangelogFileType.LANGUAGE, psi.findFile(changelog).getLanguage());
            for (var file : List.of(locale, base)) {
                var editor = open.get(file).getEditor();
                eventually(() -> editor.getHighlighter().createIterator(0).getTokenType() == FactorioLocaleHighlighter.SECTION);
            }
        } finally {
            open.values().forEach(com.intellij.openapi.util.Disposer::dispose);
        }
    }

    public void testFmtkOnlyClaimsNestedLocalesAndRootChangelogsInModsAndDependencies() throws Exception {
        Path mod = mod("alpha", "value"), dep = mod("dependency", "helper");
        var scenario = mod.resolve("scenarios/arena/locale/en/arena.cfg");
        var locales = List.of(mod.resolve("docs/locale/en/sample.cfg"), scenario,
            mod.resolve("campaigns/c/level-01/locale/en/l.cfg"), mod.resolve("tutorials/t/locale/en/t.cfg"),
            dep.resolve("locale/en/test.cfg"), dep.resolve("scenarios/arena/locale/de/arena.cfg"));
        var unrelated = List.of(mod.resolve("docs/changelog.txt"), mod.resolve("docs/locale/en/deep/other.cfg"),
            temporary.resolve("alpha-other/locale/en/test.cfg"));
        for (var path : locales) {
            String text = path.equals(scenario) ? "[arena]\ntitle=Welcome\ntitle=Duplicate\n" : "key=value";
            FactorioLocaleFileTypeTest.createFile(path, text);
        }
        var control = Files.writeString(mod.resolve("control.lua"), "local key = 'arena.title'\n");
        for (var path : unrelated) FactorioLocaleFileTypeTest.createFile(path, "Unrelated notes");
        var changelog = Files.writeString(dep.resolve("changelog.txt"), "Version: 0.1.0\n");
        var data = Files.createDirectories(temporary.resolve("data"));
        var base = data.resolve("base/locale/en/base.cfg");
        FactorioLocaleFileTypeTest.createFile(base, "key=base");
        attach(List.of(mod));
        // Let scheduled module discovery finish while services are disabled, before installing the test scope.
        for (int n = 0; n < 60; n++) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            Thread.sleep(20);
        }
        FactorioSettings.get(getProject()).serviceMode = "ENABLED";
        var manager = FactorioServerManager.get(getProject());
        var scope = scope(mod, List.of(dep));
        manager.configure(List.of(new ModLanguageScope(mod, scope.name(), scope.workspace(),
            List.of(data), scope.dependencies(), scope.config())));
        var accessor = LanguageServiceAccessor.getInstance(getProject());
        var id = manager.luaServer(control).replace(".lua.", ".locale.");
        var paths = new ArrayList<>(locales);
        paths.add(changelog);
        paths.add(base);
        paths.addAll(unrelated);
        for (Path path : paths) {
            var resource = file(path);
            assertEquals(path.toString(), locales.contains(path) || base.equals(path),
                resource.getFileType() == FactorioLocaleFileType.INSTANCE);
            assertEquals(path.toString(), changelog.equals(path), resource.getFileType() == FactorioChangelogFileType.INSTANCE);
            var psi = Objects.requireNonNull(PsiManager.getInstance(getProject()).findFile(resource));
            var servers = await(accessor.getLanguageServers(psi, null, null));
            assertEquals(path.toString(), locales.contains(path) || changelog.equals(path),
                servers.stream().anyMatch(item -> id.equals(item.getServerDefinition().getId())));
        }
        var editors = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(getProject());
        var scenarioFile = file(scenario);
        editors.openFile(scenarioFile, true);
        try {
            var store = FactorioProblems.get(getProject());
            eventually(() -> store.snapshot().problems().stream().anyMatch(p ->
                p.file().equals(scenario) && p.source().equals("factorio-locale")));
            var fmtk = server(id);
            fmtk.getServer().getTextDocumentService().didOpen(new DidOpenTextDocumentParams(
                new TextDocumentItem(control.toUri().toString(), "lua", 1, Files.readString(control))));
            assertTrue(definitions(fmtk, control, 0, 17).contains("scenarios/arena/locale/en/arena.cfg"));
        } finally {
            editors.closeFile(scenarioFile);
        }
    }

    public void testIndependentLuaAndLocaleServersAndRemoval() throws Exception {
        Path a=mod("alpha","alphaValue"),b=mod("beta","betaValue");
        var manager=FactorioServerManager.get(getProject());
        var one=scope(a,List.of()); var two=scope(b,List.of());
        WriteAction.run(() -> {
            var modules=ModuleManager.getInstance(getProject());
            var am=modules.newModule(temporary.resolve("alpha.iml"),"SOFTWAREFORGE_FACTORIO_MOD");
            var bm=modules.newModule(temporary.resolve("beta.iml"),"SOFTWAREFORGE_FACTORIO_MOD");
            ModuleRootModificationUtil.addContentRoot(am,a.toString());
            ModuleRootModificationUtil.addContentRoot(bm,b.toString());
        });
        file(a); file(b);
        FactorioModules.get(getProject()).refresh();
        FactorioSettings.get(getProject()).serviceMode="ENABLED";
        assertEquals(FactorioModules.get(getProject()).errors().toString(),2,FactorioModules.get(getProject()).mods().size());
        manager.configure(List.of(one,two));
        // Watch locale files in both mods while their editors are closed.
        manager.startServices();
        String aid=EmmyLuaServerRouting.getServerId(getProject(),file(a.resolve("control.lua")));
        String bid=EmmyLuaServerRouting.getServerId(getProject(),file(b.resolve("control.lua")));
        assertNotSame(aid,bid); assertFalse(aid.equals(bid));
        var as=server(aid); var bs=server(bid);
        assertNotSame(as.getServer(),bs.getServer());
        // Wait for asynchronous initial analysis to finish, then request real definitions.
        eventually(() -> { try { return definitions(as,a.resolve("control.lua"),0,16).contains("alpha/init.lua"); } catch(Exception e) { return false; } });
        assertTrue(definitions(bs,b.resolve("control.lua"),0,16).contains("beta/init.lua"));
        assertFalse(definitions(as,a.resolve("control.lua"),0,16).contains("beta/init.lua"));
        var al=server(aid.replace(".lua.",".locale.")); var bl=server(bid.replace(".lua.",".locale."));
        for(var pair:List.of(Map.entry(al,a),Map.entry(bl,b))) {
            Path path=pair.getValue().resolve("control.lua");
            pair.getKey().getServer().getTextDocumentService().didOpen(new DidOpenTextDocumentParams(new TextDocumentItem(path.toUri().toString(),"lua",1,Files.readString(path))));
        }
        eventually(() -> { try { return definitions(al,a.resolve("control.lua"),1,18).contains("alpha/locale/en/test.cfg"); } catch(Exception e) { return false; } });
        assertFalse(definitions(al,a.resolve("control.lua"),1,18).contains("beta/locale"));
        assertTrue(definitions(bl,b.resolve("control.lua"),1,18).contains("beta/locale/en/test.cfg"));
        var psi=Objects.requireNonNull(PsiManager.getInstance(getProject()).findFile(file(a.resolve("control.lua"))));
        var routed=await(LanguageServiceAccessor.getInstance(getProject()).getLanguageServers(psi,null,null));
        assertEquals(Set.of(aid,aid.replace(".lua.",".locale.")),new HashSet<>(routed.stream().map(i -> i.getServerDefinition().getId()).toList()));
        // Exercise real VFS watch delivery, not manually injected protocol notifications.
        VirtualFile localeDirectory=file(b.resolve("locale/en"));
        VirtualFile added=WriteAction.compute(() -> {
            var f=localeDirectory.createChildData(this,"added.cfg");
            f.setBinaryContent("[same]\nbetaAdded=Only beta\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)); return f;
        });
        eventually(() -> { try { return completions(bl,b.resolve("control.lua")).contains("same.betaAdded"); } catch(Exception e) { return false; } });
        assertFalse(completions(al,a.resolve("control.lua")).contains("same.betaAdded"));
        WriteAction.run(() -> added.delete(this));
        eventually(() -> { try { return !completions(bl,b.resolve("control.lua")).contains("same.betaAdded"); } catch(Exception e) { return false; } });
        var oldServer=as.getServer(); manager.restart();
        // Restart runs on the lifecycle executor; the accessor can still return
        // the old initialized server before that queued operation begins.
        eventually(() -> {
            try {
                var candidate=await(LanguageServerManager.getInstance(getProject()).getLanguageServer(aid));
                return candidate!=null && candidate.getServer()!=oldServer;
            } catch(Exception e) { return false; }
        });
        var restarted=server(aid); assertNotSame(oldServer,restarted.getServer());
        eventually(() -> { try { return definitions(restarted,a.resolve("control.lua"),0,16).contains("alpha/init.lua"); } catch(Exception e) { return false; } });
        WriteAction.run(() -> ModuleManager.getInstance(getProject()).disposeModule(Objects.requireNonNull(ModuleManager.getInstance(getProject()).findModuleByName("beta"))));
        FactorioModules.get(getProject()).refresh();
        manager.retain(FactorioModules.get(getProject()).mods());
        assertNull(LanguageServersRegistry.getInstance().getServerDefinition(bid));
        assertNull(LanguageServersRegistry.getInstance().getServerDefinition(bid.replace(".lua.",".locale.")));
        assertEquals("EmmyLua",EmmyLuaServerRouting.getServerId(getProject(),file(b.resolve("control.lua"))));
        assertEquals(aid,EmmyLuaServerRouting.getServerId(getProject(),file(a.resolve("control.lua"))));
        assertTrue(EmmyLuaServerRouting.getOwnedRoots(getProject()).contains(a));
        assertFalse(EmmyLuaServerRouting.getOwnedRoots(getProject()).contains(b));
    }
    public void testUnsavedDependencyReachesBothConsumers() throws Exception {
        Path a=mod("alpha","alphaValue"),b=mod("beta","betaValue"),dep=mod("dependency","unused");
        Files.delete(dep.resolve("init.lua")); Files.delete(dep.resolve("control.lua"));
        Path helper=dep.resolve("helper.lua"); Files.writeString(helper,"return { before_value = true }\n");
        for(Path root:List.of(a,b)) Files.writeString(root.resolve("control.lua"),"local dep = require('__dependency__/helper')\nlocal result = dep.\n");
        var settings=FactorioSettings.get(getProject());
        settings.serviceMode="ENABLED";
        settings.apiDocs=System.getProperty("factorio.test.apiDocs");
        settings.dependencies=dep.toString();
        attach(List.of(a,b));
        // Use the same scopes as automatic module reconciliation, which would
        // otherwise replace manually injected servers while this test uses them.
        await(CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(),new com.intellij.openapi.progress.EmptyProgressIndicator(),message -> {}); }
            catch(Exception e) { throw new CompletionException(e); }
        }));
        var manager=FactorioServerManager.get(getProject());
        manager.startServices();
        var accessor=LanguageServiceAccessor.getInstance(getProject());
        eventually(() -> accessor.getStartedServers().stream()
            .filter(item -> item.getServerDefinition().getId().startsWith("de.softwareforge.factorio.")
                && item.getServerStatus()==ServerStatus.started).count()==4);
        String aid=manager.luaServer(a.resolve("control.lua")),bid=manager.luaServer(b.resolve("control.lua"));
        var as=server(aid); var bs=server(bid);
        java.util.function.Function<LanguageServerItem,String> members=item -> {
            try {
                Path path=item==as ? a.resolve("control.lua") : b.resolve("control.lua");
                return String.valueOf(await(item.getServer().getTextDocumentService().completion(new CompletionParams(new TextDocumentIdentifier(path.toUri().toString()),new Position(1,19)))));
            } catch(Exception e) { throw new RuntimeException(e); }
        };
        eventually(() -> members.apply(bs).contains("before_value"));
        var vf=file(helper); var psi=Objects.requireNonNull(PsiManager.getInstance(getProject()).findFile(vf));
        var routed=await(LanguageServiceAccessor.getInstance(getProject()).getLanguageServers(psi,null,null));
        assertEquals(Set.of(aid,aid.replace(".lua.",".locale.")),new HashSet<>(routed.stream().map(i -> i.getServerDefinition().getId()).toList()));
        var document=Objects.requireNonNull(FileDocumentManager.getInstance().getDocument(vf));
        WriteAction.run(() -> document.setText("function unsaved_marker() end\nreturn { before_value = true, after_value = true }\n"));
        assertFalse(Files.readString(helper).contains("after_value"));
        // Verify buffer delivery directly. Analyzer 0.25.1 does not invalidate an
        // importer's cached table type until that importer is reanalyzed.
        for(var item:List.of(as,bs)) eventually(() -> {
            try { return String.valueOf(await(item.getServer().getTextDocumentService().documentSymbol(
                new DocumentSymbolParams(new TextDocumentIdentifier(helper.toUri().toString()))))).contains("unsaved_marker"); }
            catch(Exception e) { return false; }
        });
        for(var pair:List.of(Map.entry(as,a),Map.entry(bs,b))) {
            Path control=pair.getValue().resolve("control.lua");
            pair.getKey().getServer().getTextDocumentService().didOpen(new DidOpenTextDocumentParams(
                new TextDocumentItem(control.toUri().toString(),"lua",1,Files.readString(control))));
        }
        eventually(() -> members.apply(as).contains("after_value"));
        eventually(() -> members.apply(bs).contains("after_value"));
        FileDocumentManager.getInstance().saveDocument(document);
        eventually(() -> members.apply(bs).contains("after_value"));
        // A disk replacement after save proves that the mirrored unsaved document was closed.
        WriteAction.run(() -> vf.setBinaryContent("function saved_marker() end\nreturn { saved_value = true }\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        eventually(() -> {
            try { return String.valueOf(await(bs.getServer().getTextDocumentService().documentSymbol(
                new DocumentSymbolParams(new TextDocumentIdentifier(helper.toUri().toString()))))).contains("saved_marker"); }
            catch(Exception e) { return false; }
        });
    }

    /** Observe LSP4IJ's cache, without requesting dependent-file diagnostics ourselves. */
    public void testWorkspaceDiagnosticsFollowUnsavedCrossFileEdits() throws Exception {
        Path root = mod("workspacepull", "value");
        Path types = root.resolve("types.lua"), control = root.resolve("control.lua");
        String optional = "---@class Provider\n";
        String required = optional + "---@field set_values fun()\n";
        Files.writeString(types, optional);
        Files.writeString(control, "---@type Provider\nlocal settings_table = {}\nreturn settings_table\n");
        attach(List.of(root));
        for (int n = 0; n < 60; n++) { PlatformTestUtil.dispatchAllEventsInIdeEventQueue(); Thread.sleep(20); }
        FactorioSettings.get(getProject()).serviceMode = "ENABLED";
        var manager = FactorioServerManager.get(getProject());
        manager.configure(List.of(scope(root, List.of())));
        var item = server(manager.luaServer(control));
        var lease = item.keepAlive();
        var wrapper = item.getServerWrapper();
        var editors = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(getProject());
        var typesFile = file(types);
        var controlFile = file(control);
        try {
            var psi = Objects.requireNonNull(PsiManager.getInstance(getProject()).findFile(typesFile));
            await(LanguageServiceAccessor.getInstance(getProject()).getLanguageServers(psi, null, null));
            editors.openFile(typesFile, true);
            var document = Objects.requireNonNull(FileDocumentManager.getInstance().getDocument(typesFile));
            // Empty workspace reports need not allocate a closed-document cache.
            // The edit below must create a real diagnostic before we check removal.
            BooleanSupplier missing = () -> {
                var open = wrapper.getOpenedDocument(control.toUri());
                var cached = open != null ? open : wrapper.getClosedDocument(control.toUri(), false);
                return cached != null && cached.getDiagnostics().stream().anyMatch(d ->
                        d.getCode() != null && "missing-fields".equals(d.getCode().getLeft()));
            };
            assertFalse(missing.getAsBoolean());
            com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(), () -> document.setText(required));
            eventually(missing);
            com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(), () -> document.setText(optional));
            eventually(() -> !missing.getAsBoolean());
            // The same cross-file update must refresh a consumer open in the editor.
            var consumerPsi = Objects.requireNonNull(PsiManager.getInstance(getProject()).findFile(controlFile));
            await(LanguageServiceAccessor.getInstance(getProject()).getLanguageServers(consumerPsi, null, null));
            editors.openFile(controlFile, true);
            eventually(() -> wrapper.getOpenedDocument(control.toUri()) != null);
            com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(), () -> document.setText(required));
            eventually(missing);
            com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(), () -> document.setText(optional));
            eventually(() -> !missing.getAsBoolean());
        } finally {
            editors.closeFile(typesFile);
            editors.closeFile(controlFile);
            lease.dispose();
        }
    }

    private String diagnostics(LanguageServerItem item, Path path) throws Exception {
        var params = new DocumentDiagnosticParams();
        params.setTextDocument(new TextDocumentIdentifier(path.toUri().toString()));
        return String.valueOf(await(item.getServer().getTextDocumentService().diagnostic(params)));
    }

    private LanguageServerItem afterConfigRestart(FactorioServerManager manager, Path control, LanguageServerItem old) throws Exception {
        var current = new LanguageServerItem[1];
        eventually(() -> {
            try {
                current[0] = server(manager.luaServer(control));
                return current[0].getServer() != old.getServer();
            } catch (Exception e) { return false; }
        });
        return current[0];
    }

    public void testNativeModuleConfigurationsAndVfsReload() throws Exception {
        var names = List.of(".luarc.json", ".emmyrc.json", ".emmyrc.lua");
        var roots = new ArrayList<Path>();
        for (int i = 0; i < names.size(); i++) {
            Path root = mod("config"+i, "ownValue");
            Files.writeString(root.resolve("control.lua"), "print(missing_config_global)\n");
            Files.createDirectories(root.resolve("excluded"));
            Files.writeString(root.resolve("excluded/marker.lua"), "ConfigHidden = {}\n");
            Files.writeString(root.resolve("probe.lua"), "local x = ConfigHidden\n");
            String config = names.get(i).endsWith(".lua")
                ? "return { diagnostics = { disable = { 'undefined-global' } }, workspace = { ignoreDir = { './excluded' } } }"
                : "{\"diagnostics\":{\"disable\":[\"undefined-global\"]},\"workspace\":{\"ignoreDir\":[\"./excluded\"]}}";
            Files.writeString(root.resolve(names.get(i)), config);
            roots.add(root);
        }
        Path baseline = mod("baseline", "ownValue");
        Files.writeString(baseline.resolve("control.lua"), "print(missing_config_global)\n");
        roots.add(baseline);
        attach(roots);
        FactorioSettings.get(getProject()).serviceMode = "ENABLED";
        var manager = FactorioServerManager.get(getProject());
        FactorioSettings.get(getProject()).apiDocs = System.getProperty("factorio.test.apiDocs");
        await(CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(),new com.intellij.openapi.progress.EmptyProgressIndicator(),message -> {}); }
            catch(Exception e) { throw new CompletionException(e); }
        }));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        // Keep the comparison servers active while the affected mod reloads.
        manager.startServices();
        var other = server(manager.luaServer(baseline.resolve("control.lua")));
        var locale = server(manager.luaServer(baseline.resolve("control.lua")).replace(".lua.", ".locale."));
        eventually(() -> { try { return diagnostics(other, baseline.resolve("control.lua")).contains("undefined-global"); } catch (Exception e) { return false; } });
        for (int i = 0; i < names.size(); i++) {
            Path root = roots.get(i), control = root.resolve("control.lua");
            var item = server(manager.luaServer(control));
            // Positive request establishes that initial indexing has completed.
            eventually(() -> { try { return definitions(item,root.resolve("init.lua"),2,1).contains("init.lua"); } catch (Exception e) { return false; } });
            assertFalse(diagnostics(item, control), diagnostics(item, control).contains("undefined-global"));
            assertFalse(definitions(item, root.resolve("probe.lua"), 0, 13).contains("marker.lua"));
            VirtualFile config = file(root.resolve(names.get(i)));
            WriteAction.run(() -> config.delete(this));
            var deleted = afterConfigRestart(manager, control, item);
            eventually(() -> { try { return diagnostics(deleted,control).contains("undefined-global") && definitions(deleted,root.resolve("probe.lua"),0,13).contains("marker.lua"); } catch (Exception e) { return false; } });
            String disabled = names.get(i).endsWith(".lua")
                ? "return { diagnostics = { disable = { 'undefined-global' } } }"
                : "{\"diagnostics\":{\"disable\":[\"undefined-global\"]}}";
            String empty = names.get(i).endsWith(".lua") ? "return {}" : "{}";
            String filename = names.get(i);
            VirtualFile restored = WriteAction.compute(() -> {
                var created = file(root).createChildData(this, filename);
                created.setBinaryContent(disabled.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                return created;
            });
            var reloaded = afterConfigRestart(manager, control, deleted);
            eventually(() -> { try { return !diagnostics(reloaded,control).contains("undefined-global"); } catch (Exception e) { return false; } });
            WriteAction.run(() -> restored.setBinaryContent(empty.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            var edited = afterConfigRestart(manager, control, reloaded);
            eventually(() -> { try { return diagnostics(edited,control).contains("undefined-global"); } catch (Exception e) { return false; } });
            if (filename.equals(".emmyrc.json")) {
                WriteAction.run(() -> restored.setBinaryContent(disabled.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                var beforeRename = afterConfigRestart(manager, control, edited);
                eventually(() -> { try { return !diagnostics(beforeRename,control).contains("undefined-global"); } catch (Exception e) { return false; } });
                WriteAction.run(() -> restored.rename(this, "emmy-config.backup"));
                var renamed = afterConfigRestart(manager, control, beforeRename);
                eventually(() -> { try { return diagnostics(renamed,control).contains("undefined-global"); } catch (Exception e) { return false; } });
            }
            assertSame("Reload must preserve the other module's server", other.getServer(), server(manager.luaServer(baseline.resolve("control.lua"))).getServer());
            assertSame("Locale services must not restart", locale.getServer(), server(manager.luaServer(baseline.resolve("control.lua")).replace(".lua.", ".locale.")).getServer());
            assertTrue(diagnostics(other, baseline.resolve("control.lua")).contains("undefined-global"));
        }
    }

    public void testSemanticTokensObserveImmediateEdits() throws Exception {
        Path root = mod("fresh_tokens", "state"), control = root.resolve("control.lua");
        String prefix = "---@type table?\nlocal port\n";
        Files.writeString(control, prefix + "    ---\nlocal value = port\n");
        attach(List.of(root));
        var manager = FactorioServerManager.get(getProject());
        FactorioSettings.get(getProject()).serviceMode = "ENABLED";
        manager.configure(List.of(scope(root, List.of())));
        var item = server(manager.luaServer(control));
        var service = item.getServer().getTextDocumentService();
        var identifier = new TextDocumentIdentifier(control.toUri().toString());
        var params = new SemanticTokensParams(identifier);
        service.didOpen(new DidOpenTextDocumentParams(new TextDocumentItem(identifier.getUri(), "lua", 1, Files.readString(control))));
        var legend = item.getServerCapabilities().getSemanticTokensProvider().getLegend().getTokenTypes();
        int version = 1;
        try {
            for (int round = 0; round < 10; round++) {
                for (String annotation : List.of("    --- @c", "    --- @cast port -?")) {
                    service.didChange(new DidChangeTextDocumentParams(
                        new VersionedTextDocumentIdentifier(identifier.getUri(), ++version),
                        List.of(new TextDocumentContentChangeEvent(prefix + annotation + "\nlocal value = port\n"))));
                    // No diagnostic pull, retry or sleep between edit and token request.
                    var tokens = await(service.semanticTokensFull(params)).getData();
                    var names = new HashSet<String>();
                    int line = 0, column = 0;
                    for (int i = 0; i < tokens.size(); i += 5) {
                        int delta = tokens.get(i);
                        line += delta;
                        column = delta == 0 ? column + tokens.get(i + 1) : tokens.get(i + 1);
                        if (line != 2) continue;
                        int end = column + tokens.get(i + 2);
                        assertTrue("Token exceeds current annotation: " + tokens, end <= annotation.length());
                        names.add(annotation.substring(column, end) + ":" + legend.get(tokens.get(i + 3)));
                    }
                    assertTrue(names.toString(), names.contains("@:keyword"));
                    if (annotation.endsWith("@c")) assertTrue(names.toString(), names.contains("c:keyword"));
                    else for (String expected : List.of("cast:keyword", "port:variable", "-:operator", "?:operator"))
                        assertTrue(names.toString(), names.contains(expected));
                }
            }
        } finally {
            service.didClose(new DidCloseTextDocumentParams(identifier));
        }
    }

    public void testProblemsCollectLuaWorkspaceAndFmtkPushDiagnostics() throws Exception {
        Path a=mod("problemsalpha","value"),b=mod("problemsbeta","value");
        Files.writeString(a.resolve("control.lua"),"return MissingAlphaGlobal\n");
        Files.writeString(b.resolve("control.lua"),"return MissingBetaGlobal\n");
        Files.writeString(a.resolve("locale/en/test.cfg"),"[same]\nkey=first\n[same]\nother=second\n");
        Files.writeString(b.resolve("changelog.txt"),"invalid changelog line\n");
        attach(List.of(a,b));
        for(int n=0;n<60;n++){PlatformTestUtil.dispatchAllEventsInIdeEventQueue();Thread.sleep(20);}
        FactorioSettings.get(getProject()).serviceMode="ENABLED";
        var manager=FactorioServerManager.get(getProject());
        manager.configure(List.of(scope(a,List.of()),scope(b,List.of())));
        var store=FactorioProblems.get(getProject());
        var sa=server(manager.luaServer(a.resolve("control.lua")));
        var sb=server(manager.luaServer(b.resolve("control.lua")));
        var leaseA=sa.keepAlive(); var leaseB=sb.keepAlive();
        try {
            // No editor is opened: workspace reports supply both Lua files.
            eventually(()->store.snapshot().problems().stream().filter(p->p.code().equals("undefined-global")).count()>=2);
            for(Path path:List.of(a.resolve("locale/en/test.cfg"),b.resolve("changelog.txt"))) {
                var psi=Objects.requireNonNull(PsiManager.getInstance(getProject()).findFile(file(path)));
                await(LanguageServiceAccessor.getInstance(getProject()).getLanguageServers(psi,null,null));
                com.intellij.openapi.fileEditor.FileEditorManager.getInstance(getProject()).openFile(file(path),true);
            }
            eventually(()->store.snapshot().problems().stream().anyMatch(p->p.source().equals("factorio-locale")));
            eventually(()->store.snapshot().problems().stream().anyMatch(p->p.source().equals("factorio-changelog")));
            var localeFile=file(a.resolve("locale/en/test.cfg"));
            var document=Objects.requireNonNull(FileDocumentManager.getInstance().getDocument(localeFile));
            com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(),()->document.setText("[same]\nkey=fixed\n"));
            eventually(()->store.snapshot().problems().stream().noneMatch(p->p.file().equals(a.resolve("locale/en/test.cfg"))));
            assertTrue(store.snapshot().problems().stream().anyMatch(p->p.file().equals(a.resolve("control.lua"))));
            manager.configure(List.of(scope(a,List.of())));
            eventually(()->store.snapshot().modules().size()==1);
            assertTrue(store.snapshot().problems().stream().noneMatch(p->p.file().startsWith(b)));
        } finally { leaseA.dispose();leaseB.dispose(); }
    }

    public void testStartServicesWhileClientFeaturesAwaitWrapperAttachment() throws Exception {
        Path root=mod("attaching","value");
        Files.writeString(root.resolve("control.lua"),"return MissingAttachmentGlobal\n");
        attach(List.of(root));
        for(int n=0;n<60;n++){PlatformTestUtil.dispatchAllEventsInIdeEventQueue();Thread.sleep(20);}
        FactorioSettings.get(getProject()).serviceMode="ENABLED";
        var manager=FactorioServerManager.get(getProject());
        manager.configure(List.of(scope(root,List.of())));
        var definition=LanguageServersRegistry.getInstance().getServerDefinition(manager.luaServer(root.resolve("control.lua")));
        assertNotNull(definition);
        // Reproduce the interval between LSP4IJ's factory call and setServerWrapper.
        var unattached=definition.createClientFeatures();
        assertNull(unattached.getServerWrapper());
        try {
            manager.startServices();
            eventually(()->FactorioProblems.get(getProject()).snapshot().problems().stream()
                .anyMatch(p->p.code().equals("undefined-global") && p.file().equals(root.resolve("control.lua"))));
            eventually(()->LanguageServiceAccessor.getInstance(getProject()).getStartedServers().stream()
                .filter(s->s.getServerDefinition().getId().startsWith("de.softwareforge.factorio.")
                    && s.getServerStatus()==ServerStatus.started).count()==2);
            var services=List.copyOf(LanguageServiceAccessor.getInstance(getProject()).getStartedServers());
            var processes=services.stream().map(LanguageServerWrapper::getCurrentProcessId).toList();
            // Settings can create another wrapper-less preview while the server runs.
            var preview=definition.createClientFeatures();
            assertNull(preview.getServerWrapper());
            try {
                manager.startServices();manager.startServices();
                for(int n=0;n<20;n++){PlatformTestUtil.dispatchAllEventsInIdeEventQueue();Thread.sleep(20);}
                assertEquals(processes,services.stream().map(LanguageServerWrapper::getCurrentProcessId).toList());
            } finally { preview.dispose(); }
        } finally { unattached.dispose(); }
    }

    public void testRestoredProblemsTabStartsServicesAfterAutomaticModDiscovery() throws Exception {
        var project = getProject();
        FactorioSettings.get(project).serviceMode = "AUTO";
        var windows = ToolWindowManager.getInstance(project);
        var window = windows.registerToolWindow(RegisterToolWindowTask.notClosable(ToolWindowId.PROBLEMS_VIEW));
        Disposer.register(getTestRootDisposable(), () -> windows.unregisterToolWindow(ToolWindowId.PROBLEMS_VIEW));
        ProblemsViewState.getInstance(project).setSelectedTabId(FactorioProblemsPanel.TAB_ID);
        new ProblemsView().createToolWindowContent(project, window);
        var tabs = window.getContentManager();
        eventually(() -> tabs.getSelectedContent() != null
            && tabs.getSelectedContent().getComponent() instanceof FactorioProblemsPanel);
        assertEmpty(FactorioModules.get(project).mods());
        assertFalse(FactorioSettings.servicesEnabled(project));

        Path a = mod("earlyalpha", "value"), b = mod("earlybeta", "value");
        Files.writeString(a.resolve("control.lua"), "return MissingAlphaGlobal\n");
        Files.writeString(b.resolve("control.lua"), "return MissingBetaGlobal\n");
        attach(List.of(a, b));
        FactorioModules.get(project).reconcile();

        var store = FactorioProblems.get(project);
        eventually(() -> store.snapshot().modules().size() == 2);
        var expectedFiles = Set.of(a.resolve("control.lua"), b.resolve("control.lua"));
        eventually(() -> store.snapshot().problems().stream()
            .filter(p -> p.code().equals("undefined-global"))
            .map(p -> p.file()).collect(Collectors.toSet()).equals(expectedFiles));
        var accessor = LanguageServiceAccessor.getInstance(project);
        eventually(() -> accessor.getStartedServers().stream()
            .filter(s -> s.getServerDefinition().getId().startsWith("de.softwareforge.factorio.")
                && s.getServerStatus() == ServerStatus.started).count() == 4);
        assertEmpty(com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getOpenFiles());
    }

    public void testDisabledRequestDoesNotStartServicesWhenAutomaticModeIsEnabledLater() throws Exception {
        var project = getProject();
        var manager = FactorioServerManager.get(project);
        FactorioSettings.get(project).serviceMode = "DISABLED";
        manager.startServices();

        Path root = mod("lazy", "value");
        attach(List.of(root));
        FactorioSettings.get(project).serviceMode = "AUTO";
        manager.configure(List.of(scope(root, List.of())));
        String id = manager.luaServer(root.resolve("control.lua"));
        var definition = LanguageServersRegistry.getInstance().getServerDefinition(id);
        assertTrue(definition.isEnabled(project));
        var features = definition.createClientFeatures();
        try {
            assertFalse(features.keepServerAlive());
        } finally {
            features.dispose();
        }
    }

    public void testProblemsStartAllServicesWithoutEditorsAndKeepClosedFiles() throws Exception {
        Path a=mod("coldalpha","value"), b=mod("coldbeta","value");
        Files.writeString(a.resolve("control.lua"),"return MissingAlphaGlobal\n");
        Path nested=Files.createDirectories(a.resolve("scripts")).resolve("closed.lua");
        Files.writeString(nested,"return MissingClosedGlobal\n");
        Files.writeString(b.resolve("control.lua"),"return MissingBetaGlobal\n");
        attach(List.of(a,b));
        for(int n=0;n<60;n++){PlatformTestUtil.dispatchAllEventsInIdeEventQueue();Thread.sleep(20);}
        FactorioSettings.get(getProject()).serviceMode="ENABLED";
        var manager=FactorioServerManager.get(getProject());
        manager.configure(List.of(scope(a,List.of()),scope(b,List.of())));
        var store=FactorioProblems.get(getProject());
        var panel=new FactorioProblemsPanel(getProject());
        try {
            assertEmpty(com.intellij.openapi.fileEditor.FileEditorManager.getInstance(getProject()).getOpenFiles());
            // Exercise the actual UI entry point, never server(id), which starts servers itself.
            panel.selectionChangedTo(true);
            eventually(()->store.snapshot().problems().stream().filter(p->p.code().equals("undefined-global")).count()==3);
            assertTrue(store.snapshot().problems().stream().anyMatch(p->p.file().equals(nested)));
            var accessor=LanguageServiceAccessor.getInstance(getProject());
            eventually(()->accessor.getStartedServers().stream()
                .filter(s->s.getServerDefinition().getId().startsWith("de.softwareforge.factorio.") && s.getServerStatus()==ServerStatus.started).count()==4);
            var services=accessor.getStartedServers().stream()
                .filter(s->s.getServerDefinition().getId().startsWith("de.softwareforge.factorio.")).toList();
            assertTrue(services.stream().allMatch(s->s.getClientFeatures().keepServerAlive()));
            var processes=services.stream().map(LanguageServerWrapper::getCurrentProcessId).toList();
            manager.startServices();manager.startServices();
            for(int n=0;n<20;n++){PlatformTestUtil.dispatchAllEventsInIdeEventQueue();Thread.sleep(20);}
            assertEquals(processes,services.stream().map(LanguageServerWrapper::getCurrentProcessId).toList());
            var editorFile=file(a.resolve("control.lua"));
            var psi=Objects.requireNonNull(PsiManager.getInstance(getProject()).findFile(editorFile));
            await(LanguageServiceAccessor.getInstance(getProject()).getLanguageServers(psi,null,null));
            var editors=com.intellij.openapi.fileEditor.FileEditorManager.getInstance(getProject());
            editors.openFile(editorFile,true);editors.closeFile(editorFile);
            for(int n=0;n<20;n++){PlatformTestUtil.dispatchAllEventsInIdeEventQueue();Thread.sleep(20);}
            assertTrue(services.stream().allMatch(s->s.getServerStatus()==ServerStatus.started));
            assertTrue(store.snapshot().problems().stream().anyMatch(p->p.file().equals(nested)));
            manager.configure(List.of(scope(a,List.of())));
            eventually(()->services.stream().filter(s->s.getServerDefinition().getDisplayName().startsWith("coldbeta"))
                .allMatch(LanguageServerWrapper::isDisposed));
            assertTrue(store.snapshot().problems().stream().noneMatch(p->p.file().startsWith(b)));
            // New module definitions inherit the project-wide diagnostics request.
            manager.configure(List.of(scope(a,List.of()),scope(b,List.of())));
            eventually(()->store.snapshot().problems().stream().anyMatch(p->p.file().equals(b.resolve("control.lua"))));
        } finally { com.intellij.openapi.util.Disposer.dispose(panel); }
    }

    public void testGeneratedApiWithSeparateWorkspaces() throws Exception {
        Path docs=Path.of(System.getProperty("factorio.test.apiDocs"));
        org.junit.Assume.assumeTrue(Files.isRegularFile(docs.resolve("runtime-api.json")));
        Path a=mod("alpha","alphaValue"),b=mod("beta","betaValue");
        for(Path root:List.of(a,b)) Files.writeString(root.resolve("control.lua"),"local surface = game.get_surface(1)\nstorage.sensor_data = { sensors = {} }\nlocal saved = storage\nlocal util = require('util')\nlocal copy = util.table.deepcopy({})\n");
        String typePrefix = "---@type data.La";
        for (Path root : List.of(a,b)) Files.writeString(root.resolve("type-completion.lua"), typePrefix + "\nlocal lamp\n");
        Path data=docs.getParent().resolve("data");
        var imports=new ArrayList<String>();
        var targets=new ArrayList<Path>();
        for(String name:List.of("base","core","elevated-rails","quality","recycler","space-age")) {
            if(!Files.isRegularFile(data.resolve(name+"/info.json"))) continue;
            for(String separator:List.of(".","/")) {
                imports.add("__"+name+"__"+separator+"data"); targets.add(data.resolve(name+"/data.lua"));
            }
        }
        imports.add("__base__.prototypes.entity.rail-pictures"); targets.add(data.resolve("base/prototypes/entity/rail-pictures.lua"));
        imports.add("__core__/lualib/collision-mask-util"); targets.add(data.resolve("core/lualib/collision-mask-util.lua"));
        for(Path root:List.of(a,b)) for(String name:imports)
            Files.writeString(root.resolve("control.lua"),"local bundled = require('"+name+"')\n",StandardOpenOption.APPEND);
        attach(List.of(a,b));
        var settings=FactorioSettings.get(getProject());
        settings.serviceMode="ENABLED"; settings.apiDocs=docs.toString();
        await(CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(),new com.intellij.openapi.progress.EmptyProgressIndicator(),message -> {}); }
            catch(Exception e) { throw new CompletionException(e); }
        }));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        var manager=FactorioServerManager.get(getProject());
        for(Path root:List.of(a,b)) {
            var item=server(manager.luaServer(root.resolve("control.lua")));
            eventually(() -> {
                try { return String.valueOf(await(item.getServer().getTextDocumentService().hover(new HoverParams(
                    new TextDocumentIdentifier(root.resolve("control.lua").toUri().toString()),new Position(0,24))))).contains("LuaSurface"); }
                catch(Exception e) { return false; }
            });
            Path config=Definitions.cache(getProject()).resolve("language-servers/"+ModLanguageScope.identity(Toolkit.root(getProject()),root)+"/workspace/managed-emmy-config.json");
            String json=Files.readString(config);
            assertTrue(json.contains(root.toString()));
            assertFalse(json.contains((root.equals(a)?b:a).toString()));
            assertTrue(json.contains("ignoreDir"));
            var storageHover=String.valueOf(await(item.getServer().getTextDocumentService().hover(new HoverParams(
                new TextDocumentIdentifier(root.resolve("control.lua").toUri().toString()),new Position(2,17)))));
            assertTrue(storageHover,storageHover.contains("sensor_data"));
            for(String foreign:List.of("space_finish_script","silo_script","last_built_position","story_index","no_victory"))
                assertFalse(storageHover,storageHover.contains(foreign));
            String utilDefinition=definitions(item,root.resolve("control.lua"),4,26);
            assertTrue(utilDefinition,utilDefinition.contains("factorio/library/core/lualib/util.lua"));
            for(int i=0;i<imports.size();i++) {
                String target=definitions(item,root.resolve("control.lua"),5+i,27);
                assertTrue(imports.get(i)+": "+target,target.contains(targets.get(i).toUri().toString()));
            }
            var response = await(item.getServer().getTextDocumentService().completion(new CompletionParams(
                new TextDocumentIdentifier(root.resolve("type-completion.lua").toUri().toString()),
                new Position(0, typePrefix.length()))));
            assertNotNull("Generated API annotation completions", response);
            var items = response.isLeft() ? response.getLeft() : response.getRight().getItems();
            var lamp = items.stream().filter(candidate -> "LampPrototype".equals(candidate.getLabel())).findFirst();
            assertTrue("Missing data.LampPrototype in " + items, lamp.isPresent());
            assertEquals("data.LampPrototype", lamp.get().getFilterText());
            assertNotNull(lamp.get().getTextEdit());
            assertTrue(lamp.get().getTextEdit().isLeft());
            var edit = lamp.get().getTextEdit().getLeft();
            assertEquals(new Range(new Position(0, 9), new Position(0, typePrefix.length())), edit.getRange());
            assertEquals("---@type data.LampPrototype", typePrefix.substring(0, edit.getRange().getStart().getCharacter())
                + edit.getNewText() + typePrefix.substring(edit.getRange().getEnd().getCharacter()));
        }
    }

    public void testNumericDefinesUseGeneratedContracts() throws Exception {
        Path docs = Path.of(System.getProperty("factorio.test.apiDocs"));
        assertTrue("Numeric enum coverage requires Factorio API docs", Files.isRegularFile(docs.resolve("runtime-api.json")));
        Path root = mod("numeric-defines", "state"), control = root.resolve("control.lua");
        String source = """
            ---@param entity LuaEntity
            ---@param direction defines.direction
            ---@param broad number
            ---@return defines.direction
            local function rotate(entity, direction, broad)
                for line_index = 1, entity.get_max_transport_line_index() do
                    entity.get_transport_line(line_index)
                end
                entity.get_transport_line(defines.transport_line.left_line)
                entity.get_transport_line(broad) -- invalid-number
                entity.get_transport_line('bad') -- invalid-string
                local rotated = (direction + 4) % 16
                return rotated
            end
            local north = defines.direction.north
            ---@type defines.direction
            local accepted = north
            ---@type integer
            local numeric = north
            """;
        Files.writeString(control, source);
        attach(List.of(root));
        var settings = FactorioSettings.get(getProject());
        settings.serviceMode = "ENABLED"; settings.apiDocs = docs.toString();
        await(CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(), new com.intellij.openapi.progress.EmptyProgressIndicator(), message -> {}); }
            catch (Exception error) { throw new CompletionException(error); }
        }));
        var item = server(FactorioServerManager.get(getProject()).luaServer(control));
        var document = new TextDocumentIdentifier(control.toUri().toString());
        eventually(() -> {
            try { return diagnostics(item, control).contains("param-type-mismatch"); }
            catch (Exception error) { return false; }
        });
        var params = new DocumentDiagnosticParams(); params.setTextDocument(document);
        var report = await(item.getServer().getTextDocumentService().diagnostic(params)).getLeft();
        var problems = report.getItems().stream()
            .filter(d -> d.getCode() != null && !"unused".equals(d.getCode().getLeft())).toList();
        assertEquals(problems.toString(), 2, problems.size());
        assertEquals(Set.of(9, 10), problems.stream().map(d -> d.getRange().getStart().getLine())
            .collect(java.util.stream.Collectors.toSet()));
        for (var problem : problems) assertEquals("param-type-mismatch", problem.getCode().getLeft());
        String rotated = String.valueOf(await(item.getServer().getTextDocumentService().hover(
            new HoverParams(document, new Position(11, 12)))));
        assertTrue(rotated, rotated.contains("rotated: integer"));
        String north = String.valueOf(await(item.getServer().getTextDocumentService().hover(
            new HoverParams(document, new Position(14, 7)))));
        assertTrue(north, north.contains("defines.direction.north"));
        String target = definitions(item, control, 14, 34);
        assertTrue(target, target.contains("runtime-api/defines.lua"));
    }

    public void testTypedRemoteCallReturnShapes() throws Exception {
        Path docs=Path.of(System.getProperty("factorio.test.apiDocs"));
        org.junit.Assume.assumeTrue(Files.isRegularFile(docs.resolve("runtime-api.json")));
        Path root=mod("remote-return","state"), control=root.resolve("control.lua");
        String source="""
            ---@class (partial) LuaRemote.InterfaceMap
            ---@field ['fde-probe'] FdeRemoteInterface
            ---@class FdeRemoteInterface
            ---@field event fun(): defines.events
            ---@field pair fun(): string, integer?
            ---@field many fun(): integer...
            script.on_event(remote.call('fde-probe', 'event'), function(event) end)
            local event, extra = remote.call('fde-probe', 'event')
            local first, second = remote.call('fde-probe', 'pair')
            local one, two = remote.call('fde-probe', 'many')
            local fallback = remote.call('untyped-interface', 'get')
            ---@param value string
            local function needs_string(value) end
            needs_string(remote.call('fde-probe', 'event'))
            """;
        Files.writeString(control,source);
        attach(List.of(root));
        var settings=FactorioSettings.get(getProject());
        settings.serviceMode="ENABLED"; settings.apiDocs=docs.toString();
        await(CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(),new com.intellij.openapi.progress.EmptyProgressIndicator(),message -> {}); }
            catch(Exception e) { throw new CompletionException(e); }
        }));
        var item=server(FactorioServerManager.get(getProject()).luaServer(control));
        var document=new TextDocumentIdentifier(control.toUri().toString());
        eventually(() -> {
            try { return diagnostics(item,control).contains("param-type-mismatch"); }
            catch(Exception e) { return false; }
        });
        var lines=source.lines().toList();
        for(var expected:Map.of("event", "defines.events", "first", "string",
                "second", "integer?", "two", "integer").entrySet()) {
            int line=expected.getKey().equals("event") ? 7
                    : expected.getKey().equals("two") ? 9 : 8;
            String hover=String.valueOf(await(item.getServer().getTextDocumentService().hover(new HoverParams(
                    document,new Position(line,lines.get(line).indexOf(expected.getKey())+1)))));
            assertTrue(expected.getKey()+": "+hover,hover.contains(expected.getKey()+": "+expected.getValue()));
        }
        var params=new DocumentDiagnosticParams(); params.setTextDocument(document);
        var report=await(item.getServer().getTextDocumentService().diagnostic(params)).getLeft();
        var mismatches=report.getItems().stream().filter(d -> d.getCode()!=null && "param-type-mismatch".equals(d.getCode().getLeft())).toList();
        assertEquals(mismatches.toString(),1,mismatches.size());
        assertEquals(13,mismatches.getFirst().getRange().getStart().getLine());
        // Extra slots of ordinary scalar calls currently infer any in EmmyLua.
        // The known event result must not be repeated as if it were Event....
        String extra=String.valueOf(await(item.getServer().getTextDocumentService().hover(new HoverParams(
                document,new Position(7,lines.get(7).indexOf("extra")+1)))));
        assertFalse(extra,extra.contains("defines.events"));
    }

    public void testLocalisedStringArraysAndOptionalFields() throws Exception {
        Path docs=Path.of(System.getProperty("factorio.test.apiDocs"));
        org.junit.Assume.assumeTrue(Files.isRegularFile(docs.resolve("runtime-api.json")));
        Path root=mod("localised-arrays","state"), control=root.resolve("control.lua");
        // Thread is a reliable negative control: generated LuaObject currently admits
        // plain functions through callable class alternatives (an independent issue).
        String source="""
            ---@param parts LocalisedString[]
            ---@return LocalisedString
            local function _message(parts)
                game.print(parts)
                return parts
            end
            ---@param parts LocalisedString[]
            local function _cast(parts)
                ---@cast parts LocalisedString
                return parts
            end
            ---@type LocalisedString
            local _nil = nil
            ---@class FdeCaptionOptions
            ---@field caption? LocalisedString
            ---@class FdeRequiredOptions
            ---@field required true
            ---@type FdeCaptionOptions|FdeRequiredOptions
            local _options = {}
            ---@type LocalisedString
            local _invalid = coroutine.create(function() end)
            """;
        String dataSource="""
            ---@param parts data.LocalisedString[]
            ---@return data.LocalisedString
            local function _message(parts) return parts end
            ---@param parts data.LocalisedString[]
            local function _cast(parts)
                ---@cast parts data.LocalisedString
                return parts
            end
            ---@type data.LocalisedString
            local _invalid = false
            """;
        Files.writeString(control,source);
        Path data=root.resolve("data.lua"); Files.writeString(data,dataSource);
        attach(List.of(root));
        var settings=FactorioSettings.get(getProject());
        settings.serviceMode="ENABLED"; settings.apiDocs=docs.toString();
        await(CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(),new com.intellij.openapi.progress.EmptyProgressIndicator(),message -> {}); }
            catch(Exception e) { throw new CompletionException(e); }
        }));
        var item=server(FactorioServerManager.get(getProject()).luaServer(control));
        for(var entry:Map.of(control,source,data,dataSource).entrySet()) {
            eventually(() -> {
                try { return diagnostics(item,entry.getKey()).contains("assign-type-mismatch"); }
                catch(Exception e) { return false; }
            });
            var params=new DocumentDiagnosticParams();
            params.setTextDocument(new TextDocumentIdentifier(entry.getKey().toUri().toString()));
            var report=await(item.getServer().getTextDocumentService().diagnostic(params)).getLeft();
            var problems=report.getItems().stream().filter(d -> d.getCode()!=null && !"unused".equals(d.getCode().getLeft())).toList();
            assertEquals(problems.toString(),1,problems.size());
            assertEquals("assign-type-mismatch",problems.getFirst().getCode().getLeft());
            assertTrue(entry.getValue().lines().toList().get(problems.getFirst().getRange().getStart().getLine()).contains("_invalid"));
        }
    }

    public void testAsymmetricApiAttributes() throws Exception {
        Path docs=Path.of(System.getProperty("factorio.test.apiDocs"));
        org.junit.Assume.assumeTrue(Files.isRegularFile(docs.resolve("runtime-api.json")));
        Path root=mod("asymmetric","state"), control=root.resolve("control.lua");
        Files.writeString(control,"---@param burner LuaBurner\nlocal function probe(burner)\n  burner.currently_burning = 'coal'\n  local burning = burner.currently_burning\n  if burning then\n    local name = burning.name\n  end\n  burner.currently_burning = function() end\nend\n");
        attach(List.of(root));
        var settings=FactorioSettings.get(getProject());
        settings.serviceMode="ENABLED"; settings.apiDocs=docs.toString();
        await(CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(),new com.intellij.openapi.progress.EmptyProgressIndicator(),message -> {}); }
            catch(Exception e) { throw new CompletionException(e); }
        }));
        var item=server(FactorioServerManager.get(getProject()).luaServer(control));
        var document=new TextDocumentIdentifier(control.toUri().toString());
        eventually(() -> {
            try { return diagnostics(item,control).contains("assign-type-mismatch"); }
            catch(Exception e) { return false; }
        });
        String hover=String.valueOf(await(item.getServer().getTextDocumentService().hover(new HoverParams(document,new Position(3,32)))));
        for(String expected:List.of("Read:","Write:","ItemIDAndQualityIDPair")) assertTrue(hover,hover.contains(expected));
        assertTrue(hover,hover.contains("ItemWithQualityID") || (hover.contains("LuaItemPrototype") && hover.contains("string")));
        String completion=String.valueOf(await(item.getServer().getTextDocumentService().completion(new CompletionParams(document,new Position(5,25)))));
        assertTrue(completion,completion.contains("quality"));
        String readDefinition=definitions(item,control,3,32),writeDefinition=definitions(item,control,2,18);
        assertTrue(readDefinition,readDefinition.contains("LuaBurner.lua"));
        assertTrue(writeDefinition,writeDefinition.contains("LuaBurner.lua"));
        assertFalse(readDefinition.equals(writeDefinition));
        var params=new DocumentDiagnosticParams(); params.setTextDocument(document);
        var report=await(item.getServer().getTextDocumentService().diagnostic(params)).getLeft();
        var mismatches=report.getItems().stream().filter(d -> d.getCode()!=null && "assign-type-mismatch".equals(d.getCode().getLeft())).toList();
        assertEquals(mismatches.toString(),1,mismatches.size());
        assertEquals(7,mismatches.getFirst().getRange().getStart().getLine());
        // Regeneration reuses the new-format cache and still configures the same mod.
        await(CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(),new com.intellij.openapi.progress.EmptyProgressIndicator(),message -> {}); }
            catch(Exception e) { throw new CompletionException(e); }
        }));
    }

    public void testProblemsForClosedFilesInReportedMod() throws Exception {
        String originalPath=System.getProperty("factorio.test.realMods","");
        org.junit.Assume.assumeTrue("Pass -PrealMods to test a copy of LTN",!originalPath.isBlank());
        Path source=Path.of(originalPath).resolve("LogisticTrainNetwork");
        Path target=temporary.resolve("LogisticTrainNetwork");
        Files.walkFileTree(source,EnumSet.of(FileVisitOption.FOLLOW_LINKS),Integer.MAX_VALUE,new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path directory,java.nio.file.attribute.BasicFileAttributes attrs) throws java.io.IOException {
                if(Set.of(".git",".portal").contains(directory.getFileName().toString()))return FileVisitResult.SKIP_SUBTREE;
                Files.createDirectories(target.resolve(source.relativize(directory)));return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file,java.nio.file.attribute.BasicFileAttributes attrs) throws java.io.IOException {
                if(file.toString().matches(".*\\.(lua|json|cfg)$"))Files.copy(file,target.resolve(source.relativize(file)),StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
        // Deterministic markers in the disposable copy, never in the user's mod.
        Files.writeString(target.resolve("script/fde-closed-test.lua"),"return MissingClosedFileMarker\n");
        attach(List.of(target));
        for(int n=0;n<60;n++){PlatformTestUtil.dispatchAllEventsInIdeEventQueue();Thread.sleep(20);}
        var settings=FactorioSettings.get(getProject());settings.serviceMode="ENABLED";
        settings.apiDocs=System.getProperty("factorio.test.apiDocs");
        await(CompletableFuture.runAsync(()->{
            try { Definitions.generate(getProject(),new com.intellij.openapi.progress.EmptyProgressIndicator(),message->{}); }
            catch(Exception e){throw new CompletionException(e);}
        }));
        var panel=new FactorioProblemsPanel(getProject());
        try {
            assertEmpty(com.intellij.openapi.fileEditor.FileEditorManager.getInstance(getProject()).getOpenFiles());
            panel.selectionChangedTo(true);
            var store=FactorioProblems.get(getProject());
            eventually(()->store.snapshot().problems().stream().anyMatch(p->p.file().equals(target.resolve("script/fde-closed-test.lua"))));
            assertTrue("Closed real-mod files should be reported",store.snapshot().problems().stream().map(FactorioProblemsModel.Problem::file).distinct().count()>1);
        } finally { com.intellij.openapi.util.Disposer.dispose(panel); }
    }

    public void testReportedNavigationWithCopiesOfActualMods() throws Exception {
        String originalPath=System.getProperty("factorio.test.realMods","");
        org.junit.Assume.assumeTrue("Pass -PrealMods to test copies of the reported mods",!originalPath.isBlank());
        Path original=Path.of(originalPath);
        var roots=new ArrayList<Path>();
        for(String name:List.of("inventory-sensor-improved","logistics-sensor")) {
            Path source=original.resolve(name); Path target=temporary.resolve(name);
            Files.walkFileTree(source,EnumSet.of(FileVisitOption.FOLLOW_LINKS),Integer.MAX_VALUE,new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult preVisitDirectory(Path directory,java.nio.file.attribute.BasicFileAttributes attrs) throws java.io.IOException {
                    if (Set.of(".git",".portal").contains(directory.getFileName().toString())) return FileVisitResult.SKIP_SUBTREE;
                    Files.createDirectories(target.resolve(source.relativize(directory))); return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path file,java.nio.file.attribute.BasicFileAttributes attrs) throws java.io.IOException {
                    if (file.toString().matches(".*\\.(lua|json|cfg)$")) Files.copy(file,target.resolve(source.relativize(file)),StandardCopyOption.REPLACE_EXISTING);
                    return FileVisitResult.CONTINUE;
                }
            });
            roots.add(target.toRealPath());
        }
        attach(roots);
        var manager=FactorioServerManager.get(getProject()); FactorioSettings.get(getProject()).serviceMode="ENABLED";
        FactorioSettings.get(getProject()).apiDocs=System.getProperty("factorio.test.apiDocs");
        await(CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(),new com.intellij.openapi.progress.EmptyProgressIndicator(),message -> {}); }
            catch(Exception e) { throw new CompletionException(e); }
        }));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        for(Path root:roots) {
            Path controller=root.resolve("scripts/controller.lua");
            var lines=Files.readAllLines(controller); int line=0;
            while(line<lines.size() && !lines.get(line).contains("This:storage()")) line++;
            assertTrue(line<lines.size());
            int column=lines.get(line).indexOf("storage")+2; final int at=line;
            var item=server(manager.luaServer(controller));
            eventually(() -> { try { return definitions(item,controller,at,column).contains(root.getFileName()+"/lib/this.lua"); } catch(Exception e) { return false; } });
            String result=definitions(item,controller,line,column);
            Path other=root.equals(roots.get(0)) ? roots.get(1) : roots.get(0);
            assertFalse(result.contains(other.getFileName()+"/lib/this.lua"));
            Path thisFile=root.resolve("lib/this.lua");
            var source=Files.readAllLines(thisFile); int storageLine=0;
            while(storageLine<source.size() && !source.get(storageLine).contains("storage.")) storageLine++;
            assertTrue(storageLine<source.size());
            var hover=String.valueOf(await(item.getServer().getTextDocumentService().hover(new HoverParams(
                new TextDocumentIdentifier(thisFile.toUri().toString()),new Position(storageLine,source.get(storageLine).indexOf("storage")+2)))));
            assertFalse(hover,hover.contains("space_finish_script"));
            assertFalse(hover,hover.contains("last_built_position"));
            if(root.getFileName().toString().equals("logistics-sensor")) assertTrue(hover,hover.contains("sensor_data"));
        }
    }

}
