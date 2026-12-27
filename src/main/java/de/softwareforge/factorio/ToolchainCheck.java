package de.softwareforge.factorio;

import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.util.text.SemVer;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Checks the project toolchain without letting one failed command hide the other results. */
final class ToolchainCheck {
    private static final String NODE_MIN = "22.7.0";
    private static final SemVer FMTK_MIN = SemVer.parseFromText("2.2.0-16");
    private static final Pattern VERSION = Pattern.compile("(?m)^v?(\\d+\\.\\d+\\.\\d+(?:-[\\w.-]+)?(?:\\+[\\w.-]+)?)\\s*$");
    private static final Pattern GAME = Pattern.compile("(?im)^(?:Version:\\s*|Factorio )?(\\d+\\.\\d+\\.\\d+)(?=\\s|$)");
    private static final Pattern DAP = Pattern.compile("(?m)(?:^|\\s)--dap(?=\\s|$)");
    private static final Pattern GIT = Pattern.compile("(?im)^git version (\\S+)");
    private static final Pattern GPG = Pattern.compile("(?im)^gpg(?: \\([^)]+\\))? (\\d+\\.\\S+)");

    record Result(String name, String detected, String expected, boolean passed, boolean optional) {
        private static final String FORMAT = "  %-22s  %-18s  %s\n";
        static final String HEADER = " " + FORMAT.formatted("Check", "Detected", "Expected");

        String mark() { return passed ? "✓" : "✗"; }
        String columns() { return FORMAT.formatted(name, detected, expected); }
    }

    private final Project project;
    private final ProgressIndicator indicator;
    private final Consumer<String> details;
    private final FactorioToolchain.Paths tools;

    ToolchainCheck(Project project, ProgressIndicator indicator, Consumer<String> details) {
        this.project = project;
        this.indicator = indicator;
        this.details = details;
        tools = FactorioToolchain.forProject(project);
    }

    List<Result> run() throws InterruptedException {
        indicator.checkCanceled();
        String problem = FactorioCompatibility.problem();
        if (problem != null) details.accept(problem + "\n");
        String emmy = FactorioCompatibility.Installed.emmy;
        String lsp = FactorioCompatibility.Installed.lsp;
        boolean routing = FactorioCompatibility.Installed.routing;
        boolean filter = FactorioCompatibility.hasBreakpointFilter(FactorioCompatibility.class.getClassLoader());
        String node = version(VERSION, probe(() -> List.of(tools.node, "--version"), Map.of()));
        // The --version flag is read-only. The "version" subcommand edits a mod.
        String fmtk = version(VERSION, probe(() -> Toolkit.command(project, "--version"), Map.of()));
        String game = version(GAME, gameCommand("--version"));
        String help = gameCommand("--help");
        boolean dap = help != null && DAP.matcher(help).find();
        String debugger = dap ? "--dap" : "missing";
        return List.of(
            minimum("LSP4IJ", lsp, FactorioCompatibility.LSP_MIN),
            minimum("EmmyLua2", emmy, FactorioCompatibility.EMMY_MIN),
            new Result("EmmyLua2 mod routing", routing ? "available" : "missing", "required", routing, false),
            new Result("Lua breakpoint filter", filter ? "available" : "missing", "EmmyLua2 0.30.0-234+ (optional)", filter, true),
            minimum("Node.js", node, NODE_MIN),
            fmtkVersion(fmtk),
            new Result("Factorio", game, "2.1.x", game.startsWith("2.1."), false),
            new Result("Factorio debugger", help == null ? "unavailable" : debugger, "--dap", dap, false),
            optional("Git", "git", GIT),
            optional("GPG", "gpg", GPG));
    }

    // Numbered FMTK builds precede the stable release. Build metadata does not affect precedence.
    private static Result fmtkVersion(String version) {
        var detected = SemVer.parseFromText(version);
        return new Result("FMTK CLI", version, FMTK_MIN.getRawVersion() + " or newer",
            detected != null && detected.isGreaterOrEqualThan(FMTK_MIN), false);
    }

    private String gameCommand(String option) throws InterruptedException {
        return probe(() -> List.of(tools.factorio, option), FactorioInstallation.GAME_ENVIRONMENT);
    }

    private static Result minimum(String name, String version, String minimum) {
        return new Result(name, version, minimum + " or newer", FactorioCompatibility.atLeast(version, minimum), false);
    }

    private Result optional(String name, String command, Pattern format) throws InterruptedException {
        var executable = CommandEnvironment.findTool(command, tools.commandPath);
        if (executable.isEmpty()) {
            details.accept(command + " not found on Command PATH\n");
            return new Result(name + " (optional)", "not found", "any on Command PATH", false, true);
        }
        String output = probe(() -> List.of(executable.get().toString(), "--version"), Map.of());
        String detected = version(format, output);
        return new Result(name + " (optional)", detected, "any on Command PATH",
            output != null && !detected.equals("unknown"), true);
    }

    private static String version(Pattern format, String output) {
        if (output == null) return "unavailable";
        var matcher = format.matcher(output);
        return matcher.find() ? matcher.group(1) : "unknown";
    }

    private String probe(Supplier<List<String>> command, Map<String, String> env) throws InterruptedException {
        indicator.checkCanceled();
        try {
            var args = command.get();
            details.accept(String.join(" ", args) + "\n");
            return Processes.get(project).run(args, Toolkit.root(project), env, indicator, details, Duration.ofSeconds(10));
        } catch (ProcessCanceledException | InterruptedException cancelled) {
            throw cancelled;
        } catch (Exception error) {
            details.accept(error.getMessage() + "\n");
            return null;
        }
    }
}
