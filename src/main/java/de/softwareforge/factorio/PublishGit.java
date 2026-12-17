package de.softwareforge.factorio;

import com.intellij.execution.process.CapturingProcessHandler;
import com.intellij.execution.process.ProcessOutput;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/** Checks the selected mod's Git working tree before FMTK can create a release commit. */
final class PublishGit {
    private final Path mod;
    private final Map<String, String> environment;

    PublishGit(Path mod, String commandPath) {
        this.mod = mod;
        environment = CommandEnvironment.environment(commandPath);
        environment.put("LC_ALL", "C");
        environment.put("GIT_OPTIONAL_LOCKS", "0");
    }

    String describe(String tag, boolean push) throws Exception {
        var status = run("status", "--porcelain");
        if (status.getExitCode() == 128 && outsideRepository(status.getStderr())) {
            return "Working tree: no Git repository. FMTK will skip commits, tags and pushes.";
        }
        requireSuccess(status, "status");
        if (!status.getStdout().isEmpty()) {
            throw new IOException("The Git working tree has changes. Commit or remove them before publishing.");
        }
        String branch = output("branch", "--show-current");
        if (tag != null) {
            var existing = run("show-ref", "--verify", "--quiet", "refs/tags/" + tag);
            if (existing.getExitCode() == 0) {
                throw new IOException("Release tag " + tag + " already exists. Check the repository and Mod Portal before retrying.");
            }
            if (existing.getExitCode() != 1) requireSuccess(existing, "show-ref");
        }
        return "Working tree: clean\nGit branch: " + (branch.isBlank() ? "detached HEAD" : branch)
            + "\nPush destination: " + (push ? destination(branch) : "disabled")
            + "\nRelease tag: " + (tag == null ? "disabled" : tag);
    }

    private boolean outsideRepository(String error) throws IOException {
        if (!error.startsWith("fatal: not a git repository (or any ")) return false;
        // An incomplete checkout can produce the same diagnostic as an ordinary directory.
        for (Path dir = mod.toRealPath(); dir != null; dir = dir.getParent()) {
            if (!Files.notExists(dir.resolve(".git"), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return false;
        }
        return true;
    }

    private String destination(String branch) throws Exception {
        // Use the same push-remote precedence as FMTK.
        for (String key : List.of("branch." + branch + ".pushRemote", "remote.pushDefault", "branch." + branch + ".remote")) {
            var config = run("config", "--get", key);
            if (config.getExitCode() == 1 && config.getStderr().isBlank()) continue;
            requireSuccess(config, "config");
            String remote = config.getStdout().strip();
            if (remote.isEmpty()) return "No push remote";
            if (remote.equals(".")) return "Local repository";
            // A URL or scp-style destination is already the target. Keep credentials out of Git's arguments.
            if (remote.contains(":") || remote.startsWith("/") || remote.startsWith("\\\\")) {
                return ReleaseSummary.redactUrl(remote);
            }
            var urls = run("remote", "get-url", "--push", "--all", "--", remote);
            // A named remote takes precedence over a relative directory with the same name.
            if (urls.getExitCode() == 2 && isRelativeRepository(remote)) {
                return ReleaseSummary.redactUrl(remote);
            }
            requireSuccess(urls, "remote");
            return remote + " " + urls.getStdout().strip().lines().map(ReleaseSummary::redactUrl).collect(Collectors.joining(", "));
        }
        return "No push remote";
    }

    private boolean isRelativeRepository(String remote) throws Exception {
        // Git pushes from the working tree root and also tries an implicit .git suffix.
        Path root = Path.of(output("rev-parse", "--show-toplevel"));
        for (String name : List.of(remote, remote + ".git")) {
            Path target = root.resolve(name);
            if (!Files.isDirectory(target)) continue;
            // Check the exact Git directory. Repository discovery would accept any subdirectory of this mod.
            Path metadata = target.resolve(".git");
            Path gitDir = Files.exists(metadata) ? metadata : target;
            if (run("rev-parse", "--resolve-git-dir", gitDir.toString()).getExitCode() == 0) return true;
        }
        return false;
    }

    private String output(String... args) throws Exception {
        var result = run(args);
        requireSuccess(result, args[0]);
        return result.getStdout().strip();
    }

    private static void requireSuccess(ProcessOutput result, String command) throws IOException {
        if (result.getExitCode() != 0) {
            String reason = ReleaseSummary.redactUrl(result.getStderr().strip());
            if (reason.length() > 2048) reason = reason.substring(0, 2048) + "…";
            if (reason.isEmpty()) reason = "Check the repository and Command PATH before publishing.";
            throw new IOException("Git preflight failed. git " + command + " exited with code " + result.getExitCode()
                + ". " + reason);
        }
    }

    private ProcessOutput run(String... args) throws Exception {
        var command = new ArrayList<String>();
        command.add("git");
        Collections.addAll(command, args);
        var handler = new CapturingProcessHandler(CommandEnvironment.command(command, mod, environment));
        var result = handler.runProcess(5000);
        if (result.isTimeout()) throw new IOException("Git preflight timed out during git " + args[0] + ".");
        if (result.isCancelled()) throw new com.intellij.openapi.progress.ProcessCanceledException();
        return result;
    }
}
