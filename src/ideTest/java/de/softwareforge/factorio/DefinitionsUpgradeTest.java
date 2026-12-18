package de.softwareforge.factorio;

import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/** Verifies that generator upgrades replace managed API libraries without editing existing caches. */
public class DefinitionsUpgradeTest extends HeavyPlatformTestCase {
    private FactorioToolchain.Catalog savedTools;
    private final StringBuilder output = new StringBuilder();
    @Override protected void tearDown() throws Exception {
        try { FactorioServerManager.get(getProject()).configure(List.of()); }
        finally { FactorioToolchain.get().loadState(savedTools); super.tearDown(); }
    }

    public void testGeneratorUpgradeRegeneratesManagedLibraryAndReusesUnchangedInputs() throws Exception {
        var settings = FactorioSettings.get(getProject());
        settings.serviceMode = "DISABLED";
        Path root = Files.createDirectories(Toolkit.root(getProject())).toRealPath();
        Files.writeString(root.resolve("info.json"), "{\"name\":\"cache-upgrade\",\"version\":\"0.1.0\",\"factorio_version\":\"2.1\"}");
        var virtualRoot = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root);
        assertNotNull(virtualRoot);
        WriteAction.run(() -> ModuleRootModificationUtil.addContentRoot(getModule(), virtualRoot));
        FactorioModules.get(getProject()).refresh();
        assertEquals(1, FactorioModules.get(getProject()).mods().size());

        Path tools = Files.createTempDirectory(Files.createDirectories(
            Path.of(System.getProperty("factorio.test.work"))), "generator-upgrade-");
        Path docs = Files.createDirectories(tools.resolve("docs"));
        Files.writeString(docs.resolve("runtime-api.json"), "{\"application_version\":\"2.1.23\"}");
        Files.writeString(docs.resolve("prototype-api.json"), "{}");
        savedTools = FactorioToolchain.get().getState();
        var catalog = new FactorioToolchain.Catalog();
        var install = FactorioInstallation.create("Test game", tools.resolve("bin/x64/factorio").toString());
        install.apiDocs = docs.toString();
        catalog.installations.add(install);
        FactorioToolchain.get().loadState(catalog);
        Path cli = tools.resolve("generator.mjs");
        Files.writeString(cli, generator("before"));
        catalog.cli = cli.toString();
        Path before = generate(root);
        String source = "Factorio 2.1.23 API definitions from " + docs;
        assertTrue(output.toString(), output.toString().contains(source));
        assertEquals("-- before\n", Files.readString(before.resolve("defines.lua")));
        assertEquals("2.1.23", Files.readString(before.getParent().getParent().resolve("complete")));
        assertEquals(before, generate(root));
        assertTrue(output.toString(), output.toString().contains(source));
        assertEquals("before\n", Files.readString(root.resolve("generations.log")));

        Path relocated = Files.copy(cli, tools.resolve("relocated.mjs"));
        catalog.cli = relocated.toString();
        assertEquals(before, generate(root));
        assertEquals("before\n", Files.readString(root.resolve("generations.log")));

        var oldTimestamp = Files.getLastModifiedTime(relocated);
        Files.writeString(relocated, generator("after!"));
        Files.setLastModifiedTime(relocated, oldTimestamp);
        Path after = generate(root);
        assertFalse("Changed generator bytes must replace the configured API library", before.equals(after));
        assertEquals("-- after!\n", Files.readString(after.resolve("defines.lua")));
        assertEquals("-- before\n", Files.readString(before.resolve("defines.lua")));
        assertEquals(after, generate(root));
        assertEquals("before\nafter!\n", Files.readString(root.resolve("generations.log")));

        Path betaMod = Files.createDirectories(tools.resolve("beta-mod"));
        Files.writeString(betaMod.resolve("info.json"), "{\"name\":\"beta-mod\",\"version\":\"0.1.0\",\"factorio_version\":\"2.1\"}");
        var importer = new FactorioImport.Builder();
        importer.setFileToImport(betaMod.toString());
        var module = importer.commit(getProject(), null, null, null).getFirst();
        FactorioModules.get(getProject()).refresh();
        assertEquals(after, generate(root));
        assertEquals(1L, output.toString().lines().filter(source::equals).count());
        assertTrue(output.toString().contains("Configured Factorio API libraries for 2 mods."));

        var beta = FactorioInstallation.create("Beta", tools.resolve("beta/bin/x64/factorio").toString());
        var betaDocs = Files.createDirectories(tools.resolve("beta-api"));
        Files.writeString(betaDocs.resolve("runtime-api.json"), "{\"application_version\":\"2.1.24\"}");
        Files.copy(docs.resolve("prototype-api.json"), betaDocs.resolve("prototype-api.json"));
        beta.apiDocs = betaDocs.toString();
        beta.data = Files.createDirectories(tools.resolve("separate-game-data")).toString();
        catalog.installations.add(beta);
        FactorioModuleSettings.get(module).installationId = beta.id;
        FactorioModules.get(getProject()).refresh();
        assertEquals(after, generate(root));
        assertTrue(output.toString(), output.toString().contains(source));
        assertTrue(output.toString(), output.toString().contains("Factorio 2.1.24 API definitions from " + betaDocs));
        Path betaConfig = Definitions.cache(getProject()).resolve("language-servers/"
            + ModLanguageScope.identity(root, betaMod.toRealPath()) + "/workspace/managed-emmy-config.json");
        var betaLibraries = PathsAndMods.read(betaConfig).getAsJsonObject("workspace").getAsJsonArray("library");
        assertEquals(beta.data, betaLibraries.get(1).getAsJsonObject().get("path").getAsString());
        var betaLibrary = Path.of(betaLibraries.get(0).getAsString());
        assertFalse(betaLibrary.equals(after));
        assertEquals("2.1.24", Files.readString(betaLibrary.getParent().getParent().resolve("complete")));
    }

    private Path generate(Path root) throws Exception {
        output.setLength(0);
        var generation = CompletableFuture.runAsync(() -> {
            try { Definitions.generate(getProject(), new EmptyProgressIndicator(), output::append); }
            catch (Exception error) { throw new CompletionException(error); }
        });
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!generation.isDone() && System.nanoTime() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            Thread.sleep(20);
        }
        generation.get(1, TimeUnit.SECONDS);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        Path managed = Definitions.cache(getProject()).resolve("language-servers/"
            + ModLanguageScope.identity(root, root) + "/workspace/managed-emmy-config.json");
        var libraries = PathsAndMods.read(managed).getAsJsonObject("workspace").getAsJsonArray("library");
        assertEquals(1, libraries.size());
        return Path.of(libraries.get(0).getAsString());
    }

    private static String generator(String marker) {
        return """
            import {mkdirSync, writeFileSync, appendFileSync} from 'node:fs';
            import {resolve} from 'node:path';
            if (process.argv[2] !== 'docs' || process.argv[5] !== 'emmylua') {
                throw new Error('Expected the EmmyLua docs command');
            }
            const library = resolve(process.argv[3], 'factorio/library');
            mkdirSync(library, {recursive: true});
            writeFileSync(resolve(library, 'defines.lua'), '-- %s\\n');
            appendFileSync(resolve('generations.log'), '%s\\n');
            """.formatted(marker, marker);
    }
}
