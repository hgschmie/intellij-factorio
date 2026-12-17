package de.softwareforge.factorio;

import com.google.gson.JsonObject;
import java.nio.file.*;
import java.util.*;

/** Builds read-only confirmations for the selected Mod Portal operation. */
public final class ReleaseSummary {
    private ReleaseSummary() {}

    /** Distinguishes FMTK portal operations from optional credential use by package hooks. */
    public enum KeyPolicy { REQUIRED, OPTIONAL_FOR_HOOKS, NONE }

    /** Presents the operation's scope and the button that authorizes it. */
    public record Preview(String title, String acceptText, String message, KeyPolicy keyPolicy) {
        public Preview(String title, String acceptText, String message) {
            this(title, acceptText, message, KeyPolicy.REQUIRED);
        }
    }

    /**
     * Describes the exact CLI operation before credentials are requested or the command runs.
     * Only a full publish inspects release configuration and Git state.
     * @param mod selected mod directory
     * @param arguments CLI action and any selected ZIP argument
     * @param configPath optional FMTK configuration file
     * @param commandPath executable search path for the publish Git preview
     * @return action-specific confirmation text and labels
     */
    public static Preview create(Path mod,List<String> arguments,String configPath,String commandPath) throws Exception {
        String action=arguments.getFirst();
        JsonObject info=PathsAndMods.read(mod.resolve("info.json"));
        JsonObject options=info.has("package") && info.get("package").isJsonObject()
            ? info.getAsJsonObject("package") : new JsonObject();
        String identity="Mod: "+info.get("name").getAsString()+"\nDirectory: "+mod+"\nPortal: https://mods.factorio.com";
        if(action.equals("details")) {
            String readme=option(options,"readme","readme.md");
            String faq=option(options,"faq","faq.md");
            String images="Local Markdown images may be uploaded according to the package's Markdown settings.";
            if(options.has("gallery") && !options.get("gallery").isJsonNull()) {
                boolean prune=!options.has("prune_gallery") || !options.get("prune_gallery").isJsonPrimitive()
                    || !options.get("prune_gallery").getAsJsonPrimitive().isBoolean()
                    || options.get("prune_gallery").getAsBoolean();
                images+="\nGallery patterns: "+options.get("gallery")
                    +"\nThe portal gallery will be reordered"+(prune?" and images outside the synchronized set removed.":"; existing images will be retained.");
            }
            return new Preview("Synchronize Mod Portal Details","Synchronize Details",identity
                +"\n\nUpdate the title, homepage and summary from info.json."
                +"\nDescription source (if present): "+readme+"\nFAQ source (if present): "+faq
                +"\n"+images
                +"\n\nNo release ZIP is uploaded. The local version and Git repository are unchanged.");
        }
        if(action.equals("upload")) {
            if(arguments.size()!=2)throw new IllegalArgumentException("Select the release ZIP to upload");
            return new Preview("Upload Mod ZIP","Upload ZIP",identity+"\n\nRelease ZIP: "+arguments.get(1)
                +"\nUpload this existing archive as a mod release."
                +"\nThe local version and Git repository are unchanged. Portal details are not synchronized.");
        }
        if(!action.equals("publish"))throw new IllegalArgumentException("No portal confirmation for "+action);
        JsonObject config=new JsonObject();
        Path configFile=configPath.isBlank()?Path.of(System.getProperty("user.home"),".fmtk/config.json"):Path.of(configPath);
        if(Files.isRegularFile(configFile))config=PathsAndMods.read(configFile);
        String tag=config.has("package.tagName")?config.get("package.tagName").getAsString():"$VERSION";
        tag=tag.replace("$VERSION",info.get("version").getAsString()).replace("$MODNAME",info.get("name").getAsString());
        KeyPolicy keyPolicy = publishKeyPolicy(options);
        String portal = switch (keyPolicy) {
            case REQUIRED -> "https://mods.factorio.com";
            case NONE -> "upload disabled";
            case OPTIONAL_FOR_HOOKS -> "automatic upload disabled. Choose Publish with Portal Key to share the key with all package hooks for this run.";
        };
        String git = new PublishGit(mod, commandPath).describe(enabled(options, "no_git_tag") ? null : tag,
            !enabled(options, "no_git_push"));
        return new Preview("Publish Mod","Publish", "Action: "+action+"\nMod: "+info.get("name").getAsString()+"\nVersion: "+info.get("version").getAsString()+"\nDirectory: "+mod+
            "\nPortal: "+portal+"\n"+git+
            "\nCommit author: "+(config.has("package.autoCommitAuthor")?config.get("package.autoCommitAuthor").getAsString():"compilatron <compilatron@justarandomgeek.com>")+
            "\nCommitter and signing: Git configuration"+
            "\nPackage options and hooks:\n"+info.get("package")+
            "\nPublish performs configured hooks, commits/tags, portal upload/details, version increment and Git push unless disabled by package options."+
            "\nFMTK can commit and tag before uploading. Failure or cancellation does not undo completed steps.", keyPolicy);
    }
    private static KeyPolicy publishKeyPolicy(JsonObject options) {
        if (!enabled(options, "no_portal_upload")) return KeyPolicy.REQUIRED;
        if (options.has("scripts") && options.get("scripts").isJsonObject()) {
            var scripts = options.getAsJsonObject("scripts");
            for (String hook : List.of("prepublish", "datestamp", "compile", "prepackage", "publish", "postpublish", "version")) {
                var script = scripts.get(hook);
                if (script != null && script.isJsonPrimitive() && !script.getAsString().isBlank()) {
                    return KeyPolicy.OPTIONAL_FOR_HOOKS;
                }
            }
        }
        return KeyPolicy.NONE;
    }
    private static boolean enabled(JsonObject options, String name) {
        return options.has(name) && options.get(name).isJsonPrimitive() && options.get(name).getAsBoolean();
    }
    private static String option(JsonObject options,String name,String fallback) {
        return options.has(name) && !options.get(name).isJsonNull()?options.get(name).getAsString():fallback;
    }
    /** Masks URL credentials and common query tokens in destinations and Git diagnostics. */
    public static String redactUrl(String text) {
        return text.replaceAll("(?i)\\b([a-z][a-z0-9+.-]{0,31}://)[^/\\s]+@", "$1[redacted]@")
            .replaceAll("(?i)([?&](?:token|key|access_token)=)[^&\\s]+", "$1[redacted]");
    }
}
