package de.softwareforge.factorio;

import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import java.io.IOException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Builds independent mod workspaces, serializing automatic and manual runs within one project. */
public final class Definitions {
    static final String API_TARGET = "emmylua";
    // Include the annotation contract in the cache even with a user-supplied CLI.
    static final String API_FORMAT = "asymmetric-fields-v1";
    public static Path cache(Project project) {
        return PathManager.getSystemDir().resolve("softwareforge-factorio").resolve(Integer.toHexString(Toolkit.root(project).toString().hashCode()));
    }

    /** Publishes all usable scopes before reporting any per-mod setup failures to the caller. */
    public static void generate(Project project, ProgressIndicator indicator, Consumer<String> log) throws Exception {
        var cache = project.getService(DefinitionCache.class);
        var lock = cache.generation;
        while (!lock.tryLock(100, TimeUnit.MILLISECONDS)) indicator.checkCanceled();
        try {
            indicator.checkCanceled();
            new Definitions(project, indicator, log, cache).configure();
        } finally {
            lock.unlock();
        }
    }

    private final DefinitionCache store;
    private final Project project;
    private final ProgressIndicator indicator;
    private final Consumer<String> log;
    private final Path root, cache;
    private final FactorioModules registry;
    private final Inputs<Path> libraries = new Inputs<>();
    private final Inputs<List<Path>> archives = new Inputs<>();

    // A transient failure may reuse a running server only for the same mod and requested settings.
    record Setup(ModDiscovery.Mod mod, String toolchain, String dependencies, String ignoreDir, String ignoreGlobs) {}

    private Definitions(Project project, ProgressIndicator indicator, Consumer<String> log, DefinitionCache store) {
        this.store = store;
        this.project = project;
        this.indicator = indicator;
        this.log = log;
        root = Toolkit.root(project);
        cache = cache(project);
        registry = FactorioModules.get(project);
    }

    private void configure() throws Exception {
        var mods = registry.mods();
        if (mods.isEmpty()) library(FactorioToolchain.forProject(project).apiDocsDirectory());
        var scopes = new ArrayList<ModLanguageScope>();
        var requested = new HashMap<Path, Setup>();
        var failed = new LinkedHashSet<Path>();
        var errors = new LinkedHashMap<String, List<String>>();
        Exception cause = null;
        for (var mod : mods) {
            indicator.checkCanceled();
            try {
                var installation = FactorioToolchain.forModule(project, registry.module(mod));
                var settings = FactorioSettings.get(project);
                var setup = new Setup(mod, PathsAndMods.JSON.toJson(installation), registry.dependencies(mod),
                    settings.libraryIgnoreDir, settings.libraryIgnoreGlobs);
                requested.put(mod.root(), setup);
                scopes.add(scope(setup, installation));
            } catch (ProcessCanceledException | InterruptedException cancelled) {
                throw cancelled;
            } catch (Exception error) {
                failed.add(mod.root());
                String reason = Objects.toString(error.getMessage(), error.getClass().getSimpleName());
                errors.computeIfAbsent(reason, key -> new ArrayList<>()).add(mod.name());
                if (cause == null || error instanceof Processes.CommandFailed) cause = error;
            }
        }
        indicator.checkCanceled();
        FactorioServerManager.get(project).configure(scopes, failed, requested);
        store.prune(cache);
        log.accept("Configured Factorio API libraries for " + scopes.size() + (scopes.size() == 1 ? " mod.\n" : " mods.\n"));
        if (!errors.isEmpty()) {
            var summary = new StringJoiner("\n");
            errors.forEach((reason, names) -> summary.add(String.join(", ", names) + ": " + reason));
            String message = summary.toString();
            log.accept(message + "\n");
            throw new IOException(message, cause);
        }
    }

    private ModLanguageScope scope(Setup setup, FactorioToolchain.Paths installation) throws Exception {
        var mod = setup.mod();
        var shared = List.of(library(installation.apiDocsDirectory()));
        var dependencies = new LinkedHashSet<Path>();
        for (Path path : PathsAndMods.lines(setup.dependencies())) {
            indicator.checkCanceled();
            Path dependency = ModLanguageScope.canonical(root.resolve(path));
            if (Files.isRegularFile(dependency) && dependency.toString().endsWith(".zip")) {
                dependencies.addAll(archives.resolve(dependency, () -> unpack(dependency)));
            } else if (Files.isRegularFile(dependency.resolve("info.json"))) {
                dependencies.add(dependency);
            } else {
                throw new IllegalArgumentException("Select an individual dependency mod folder or ZIP: " + dependency);
            }
        }
        dependencies.remove(mod.root());
        var packages = List.copyOf(dependencies);
        Path workspace = cache.resolve("language-servers/" + ModLanguageScope.identity(root, mod.root())).resolve("workspace");
        var perMod = ModLanguageScope.configuration(mod.root(), shared, packages);
        var paths = new ArrayList<>(shared);
        Path data = installation.dataDirectory();
        if (Files.isDirectory(data)) {
            FactorioLibrary.add(perMod, data, setup.ignoreDir(), setup.ignoreGlobs());
            paths.add(data);
        }
        PathsAndMods.write(workspace.resolve("managed-emmy-config.json"), perMod);
        return new ModLanguageScope(mod.root(), mod.name(), workspace, paths, packages, perMod);
    }

    private Path library(Path docs) throws Exception {
        return libraries.resolve(docs, () -> generateApi(docs));
    }

    // One generation run may have many consumers of the same broken generator or ZIP.
    private static final class Inputs<T> {
        private final Map<Path, T> values = new HashMap<>();
        private final Map<Path, Exception> failures = new HashMap<>();

        T resolve(Path path, Callable<T> load) throws Exception {
            if (failures.containsKey(path)) throw failures.get(path);
            if (!values.containsKey(path)) {
                try {
                    values.put(path, load.call());
                } catch (Exception error) {
                    failures.put(path, error);
                    throw error;
                }
            }
            return values.get(path);
        }
    }

    private Path generateApi(Path docs) throws Exception {
        Path runtime = docs.resolve("runtime-api.json"), prototypes = docs.resolve("prototype-api.json");
        if (!Files.isRegularFile(runtime) || !Files.isRegularFile(prototypes)) {
            throw new IllegalArgumentException("Missing runtime-api.json or prototype-api.json in " + docs + ". Check the installation in Factorio settings.");
        }
        var digest = MessageDigest.getInstance("SHA-256");
        digest.update((API_TARGET + ":" + API_FORMAT + ":managed-v2").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for (Path input : List.of(runtime, prototypes, Toolkit.cli(project))) hash(digest, input);
        Path generated = cache.resolve("api-" + key(digest));
        store.use(generated, indicator::checkCanceled);
        Path marker = generated.resolve("complete");
        String version;
        if (Files.isRegularFile(marker)) {
            // The cache records the docs version, which may differ from the selected game executable.
            version = Files.readString(marker).strip();
        } else {
            version = PathsAndMods.read(runtime).get("application_version").getAsString();
            DefinitionCache.publish(generated, version, staging -> {
                var command = Toolkit.command(project, "docs", staging.toString(), "--target", API_TARGET,
                    "--docs", runtime.toString(), "--protos", prototypes.toString(),
                    "--docbase", "https://lua-api.factorio.com/" + version);
                Processes.get(project).run(command, root, Map.of(), indicator, log, Duration.ofMinutes(2));
                indicator.checkCanceled();
                if (!Files.isDirectory(staging.resolve("factorio/library"))) {
                    throw new IOException("FMTK did not generate the Factorio API library.");
                }
            });
        }
        Path library = generated.resolve("factorio/library").toRealPath();
        log.accept("Factorio " + version + " API definitions from " + docs + "\n");
        return library;
    }

    private List<Path> unpack(Path archive) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        hash(digest, archive);
        Path directory = cache.resolve("dependencies");
        String hash = key(digest);
        Path legacy = directory.resolve(hash);
        Path managed = directory.resolve("zip-" + hash);
        // Reuse or repair pre-1.1.2 extractions. Older IDEs cannot lease them during cleanup.
        Path target = Files.isDirectory(legacy, LinkOption.NOFOLLOW_LINKS) && !Files.exists(managed) ? legacy : managed;
        if (target.equals(managed)) store.use(target, indicator::checkCanceled);
        if (!Files.isRegularFile(target.resolve("complete"))) {
            DefinitionCache.publish(target, "ok", staging -> {
                PathsAndMods.extract(archive, staging, indicator::checkCanceled);
                if (PathsAndMods.mods(staging).isEmpty()) throw new IOException("No Factorio mod in " + archive);
            });
        }
        var mods = PathsAndMods.mods(target.toRealPath());
        if (mods.isEmpty()) throw new IOException("No Factorio mod in " + archive);
        return mods;
    }

    private void hash(MessageDigest digest, Path file) throws IOException {
        try (var input = Files.newInputStream(file)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) {
                indicator.checkCanceled();
                digest.update(buffer, 0, count);
            }
        }
    }

    private static String key(MessageDigest digest) {
        return HexFormat.of().formatHex(digest.digest()).substring(0, 24);
    }
}
