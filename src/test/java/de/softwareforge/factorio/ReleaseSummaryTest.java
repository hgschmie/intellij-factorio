package de.softwareforge.factorio;

import com.intellij.openapi.progress.ProcessCanceledException;
import de.softwareforge.factorio.FactorioActions.Command;
import de.softwareforge.factorio.FactorioActions.Command.KeyChoice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ReleaseSummaryTest {
    @TempDir Path root;

    private void mod(String options) throws Exception {
        Files.writeString(root.resolve("info.json"), """
            {"name":"example","version":"3.4.3","package":%s}
            """.formatted(options));
    }

    @Test void detailsRouteConfirmsMetadataWithoutInspectingPublishConfiguration() throws Exception {
        mod("""
            {"sync_portal_details":false,"git_publish_branch":"master",
             "readme":"portal/description.md","faq":"portal/questions.md"}
            """);
        Path invalidPublishConfig=root.resolve("config.json");
        Files.writeString(invalidPublishConfig,"not valid JSON");
        var arguments=new FactorioActions.Details().initialArguments();
        assertEquals(List.of("details"),arguments);
        var preview=ReleaseSummary.create(root,arguments,invalidPublishConfig.toString(),root.resolve("no-git").toString());
        assertEquals("Synchronize Mod Portal Details",preview.title());
        assertEquals("Synchronize Details",preview.acceptText());
        assertTrue(preview.message().contains("portal/description.md"));
        assertTrue(preview.message().contains("portal/questions.md"));
        assertTrue(preview.message().contains("title, homepage and summary"));
        assertTrue(preview.message().contains("No release ZIP is uploaded"));
        assertTrue(preview.message().contains("local version and Git repository are unchanged"));
        for(String irrelevant:List.of("Release tag:","Push destination:","Commit author:","Publish performs","sync_portal_details"))
            assertFalse(preview.message().contains(irrelevant),irrelevant);
    }

    @Test void detailsShowsDefaultSourcesAndGalleryRemovalPolicy() throws Exception {
        mod("{}");
        var basic=ReleaseSummary.create(root,List.of("details"),"","").message();
        assertTrue(basic.contains("readme.md"));
        assertTrue(basic.contains("faq.md"));
        assertFalse(basic.contains("reordered"));
        mod("{\"gallery\":[\"screenshots/*.png\"]}");
        var pruning=ReleaseSummary.create(root,List.of("details"),"","").message();
        assertTrue(pruning.contains("screenshots/*.png"));
        assertTrue(pruning.contains("images outside the synchronized set removed"));
        mod("{\"gallery\":[],\"prune_gallery\":false}");
        var retaining=ReleaseSummary.create(root,List.of("details"),"","").message();
        assertTrue(retaining.contains("existing images will be retained"));
        assertFalse(retaining.contains("removed"));
    }

    @Test void uploadRouteConfirmsOnlyTheSelectedArchive() throws Exception {
        mod("{}");
        assertEquals(List.of("upload"),new FactorioActions.Upload().initialArguments());
        var zip=root.resolve("example_3.4.3.zip").toString();
        var preview=ReleaseSummary.create(root,List.of("upload",zip),"",root.resolve("no-git").toString());
        assertEquals("Upload Mod ZIP",preview.title());
        assertEquals("Upload ZIP",preview.acceptText());
        assertTrue(preview.message().contains(zip));
        assertTrue(preview.message().contains("existing archive"));
        assertFalse(preview.message().contains("Publish performs"));
        assertThrows(IllegalArgumentException.class,()->ReleaseSummary.create(root,List.of("upload"),"",""));
    }

    @Test void publishRetainsItsReleaseSideEffectWarning() throws Exception {
        mod("{}");
        initRepository();
        var arguments=new FactorioActions.Publish().initialArguments();
        assertEquals(List.of("publish"),arguments);
        var preview=ReleaseSummary.create(root,arguments,"","");
        assertEquals("Publish Mod",preview.title());
        assertEquals("Publish",preview.acceptText());
        assertTrue(preview.message().contains("Release tag: 3.4.3"));
        assertTrue(preview.message().contains("version increment and Git push"));
        assertTrue(preview.message().contains("before uploading"));
        assertEquals(ReleaseSummary.KeyPolicy.REQUIRED, preview.keyPolicy());
        assertEquals(KeyChoice.SAVED_OR_PROMPT, Command.keyChoice(preview.keyPolicy(), 0));
        assertEquals(KeyChoice.NEW, Command.keyChoice(preview.keyPolicy(), 1));
    }

    @Test void publishShowsActualPushDestinationAndPreventsRepeatingATag() throws Exception {
        mod("{}");
        initRepository();
        git("remote", "add", "origin", "https://fetch.invalid/mod");
        git("config", "branch.main.remote", "origin");
        git("remote", "set-url", "--push", "origin", "https://user:secret@push.invalid/mod");
        String message = publish("").message();
        assertTrue(message.contains("Working tree: clean"));
        assertTrue(message.contains("origin https://[redacted]@push.invalid/mod"));
        assertFalse(message.contains("fetch.invalid"));
        assertFalse(message.contains("secret"));
        git("tag", "--no-sign", "3.4.3");
        var conflict = assertThrows(java.io.IOException.class, () -> publish(""));
        assertTrue(conflict.getMessage().contains("3.4.3 already exists"));
    }

    @Test void directPushUrlsFollowGitPrecedenceAndHideCredentials() throws Exception {
        mod("{}");
        initRepository();
        for (String key : List.of("branch.main.remote", "remote.pushDefault", "branch.main.pushRemote")) {
            git("config", key, "https://me:secret@push.invalid/" + key + "?token=private");
            String message = publish("").message();
            assertTrue(message.contains("Push destination: https://[redacted]@push.invalid/" + key + "?token=[redacted]"));
            assertFalse(message.contains("secret"));
            assertFalse(message.contains("private"));
        }
        git("config", "branch.main.pushRemote", "git@push.invalid:team/mod.git");
        assertTrue(publish("").message().contains("Push destination: git@push.invalid:team/mod.git"));
        git("config", "branch.main.pushRemote", "missing");
        assertThrows(java.io.IOException.class, () -> publish(""));
    }

    @Test void relativePushPathsStillGiveNamedRemotesPrecedence() throws Exception {
        mod("{}");
        initRepository();
        Files.writeString(root.resolve(".git/info/exclude"), "repos/\n");
        git("init", "--bare", "repos/mod.git");
        git("config", "remote.pushDefault", "repos/mod.git");
        assertTrue(publish("").message().contains("Push destination: repos/mod.git\n"));
        git("remote", "add", "repos/mod.git", "https://push.invalid/named");
        assertTrue(publish("").message().contains("Push destination: repos/mod.git https://push.invalid/named"));
    }

    @Test void ordinaryDirectoriesAreNotPushDestinations() throws Exception {
        mod("{}");
        initRepository();
        Files.createDirectory(root.resolve("graphics"));
        for (String remote : List.of("graphics", "./graphics")) {
            git("config", "remote.pushDefault", remote);
            var failure = assertThrows(java.io.IOException.class, () -> publish(""));
            assertTrue(failure.getMessage().contains(remote), failure.getMessage());
        }
    }

    @Test void nestedModResolvesLocalRepositoriesFromTheWorkingTreeRoot() throws Exception {
        mod("{}");
        initRepository();
        Files.writeString(root.resolve(".git/info/exclude"), "repos/\nmods/\n");
        var nested = Files.createDirectories(root.resolve("mods/example"));
        Files.copy(root.resolve("info.json"), nested.resolve("info.json"));
        git("init", "--bare", "repos/mod.git");
        git("init", "-b", "other", "repos/checkout");
        for (String remote : List.of("repos/mod.git", "repos/mod", "./repos/checkout")) {
            git("config", "remote.pushDefault", remote);
            var preview = ReleaseSummary.create(nested, List.of("publish"), "", "");
            assertTrue(preview.message().contains("Push destination: " + remote + "\n"));
        }
        git("init", "--bare", "mods/example/child.git");
        git("config", "remote.pushDefault", "child.git");
        assertThrows(java.io.IOException.class, () -> ReleaseSummary.create(nested, List.of("publish"), "", ""));
    }

    @Test void disabledPublishStepsDoNotRequestKeysOrRequireRemotesOrTags() throws Exception {
        mod("""
            {"no_git_push":true,"no_git_tag":true,"no_portal_upload":true}
            """);
        initRepository();
        git("config", "remote.pushDefault", "missing");
        git("tag", "--no-sign", "3.4.3");
        var preview = publish("");
        assertEquals(ReleaseSummary.KeyPolicy.NONE, preview.keyPolicy());
        assertEquals(KeyChoice.NONE, Command.keyChoice(preview.keyPolicy(), 0));
        assertThrows(ProcessCanceledException.class, () -> Command.keyChoice(preview.keyPolicy(), 1));
        assertTrue(preview.message().contains("Release tag: disabled"));
        assertTrue(preview.message().contains("Push destination: disabled"));
    }

    @Test void customUploadHooksCanExplicitlyReceiveThePortalKey() throws Exception {
        for (String hook : List.of("publish", "postpublish")) {
            mod("""
                {"no_portal_upload":true,"scripts":{"%s":"custom upload"}}
                """.formatted(hook));
            var preview = publish("");
            assertEquals(ReleaseSummary.KeyPolicy.OPTIONAL_FOR_HOOKS, preview.keyPolicy());
            assertTrue(preview.message().contains("Publish with Portal Key"));
            assertEquals(KeyChoice.NONE, Command.keyChoice(preview.keyPolicy(), 0));
            assertEquals(KeyChoice.SAVED_OR_PROMPT, Command.keyChoice(preview.keyPolicy(), 1));
            assertThrows(ProcessCanceledException.class, () -> Command.keyChoice(preview.keyPolicy(), 2));
            assertThrows(ProcessCanceledException.class, () -> Command.keyChoice(preview.keyPolicy(), -1));
        }
    }

    @Test void distinguishesAnOrdinaryFolderFromABrokenRepository() throws Exception {
        mod("{}");
        assertTrue(publish("").message().contains("no Git repository"));
        Files.createDirectory(root.resolve(".git"));
        assertThrows(java.io.IOException.class, () -> publish(""));
    }

    @Test void drainsBothPipesAndStopsOnDirtyOrUnknownState() throws Exception {
        mod("{}");
        var tools = Files.createDirectory(root.resolve("tools"));
        var executable = tools.resolve("git");
        Files.writeString(executable, "#!/bin/sh\nprintf '%200000s' warning >&2\nprintf '%200000s' dirty\n");
        assertTrue(executable.toFile().setExecutable(true));
        var dirty = assertThrows(java.io.IOException.class, () -> publish(tools.toString()));
        assertTrue(dirty.getMessage().contains("working tree has changes"), dirty.getMessage());
        Files.writeString(executable, "#!/bin/sh\necho 'fatal: bad config for https://me:secret@host/repo?token=private' >&2\nexit 128\n");
        var failed = assertThrows(java.io.IOException.class, () -> publish(tools.toString()));
        assertTrue(failed.getMessage().contains("git status exited with code 128"), failed.getMessage());
        assertTrue(failed.getMessage().contains("fatal: bad config for https://[redacted]@host/repo?token=[redacted]"));
        assertFalse(failed.getMessage().contains("secret"));
        assertFalse(failed.getMessage().contains("private"));
    }

    private ReleaseSummary.Preview publish(String commandPath) throws Exception {
        return ReleaseSummary.create(root, List.of("publish"), "", commandPath);
    }

    private void initRepository() throws Exception {
        git("init", "-b", "main");
        git("add", "info.json");
        git("-c", "user.name=Test", "-c", "user.email=test@example.invalid", "commit", "--no-gpg-sign", "-m", "fixture");
    }

    private void git(String... args) throws Exception {
        var command = new java.util.ArrayList<>(List.of("git", "-c", "core.hooksPath=disabled-hooks"));
        command.addAll(List.of(args));
        var process = new ProcessBuilder(command).directory(root.toFile()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(0, process.waitFor(), output);
    }
}
