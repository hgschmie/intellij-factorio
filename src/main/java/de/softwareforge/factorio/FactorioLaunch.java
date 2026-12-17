package de.softwareforge.factorio;

import com.google.gson.*;
import java.util.*;

/** Keeps the original DAP launch settings while the editor changes individual Factorio arguments. */
final class FactorioLaunch {
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final List<String> PATH_OPTIONS = List.of("--load-game", "--mod-directory", "--config");
    private final String source;
    private final JsonObject launch;
    private final List<String> arguments = new ArrayList<>();
    private final List<String> extra = new ArrayList<>();
    private final Map<String, PathOption> paths = new LinkedHashMap<>();

    private record PathOption(int index, boolean inline, String value) {}

    FactorioLaunch(String source) {
        this.source = source;
        launch = JSON.fromJson(source, JsonObject.class);
        if (launch == null) throw new JsonParseException("Expected a launch object");
        if (!launch.has("factorioArgs")) return;
        var args = launch.get("factorioArgs");
        if (!args.isJsonArray()) throw new JsonParseException("Expected an array of Factorio arguments");
        for (var arg : args.getAsJsonArray()) {
            if (!arg.isJsonPrimitive() || !arg.getAsJsonPrimitive().isString())
                throw new JsonParseException("Expected a string argument");
            arguments.add(arg.getAsString());
        }
        for (int i = 0; i < arguments.size(); i++) {
            String arg = arguments.get(i);
            int separator = arg.indexOf('=');
            String name = separator < 0 ? arg : arg.substring(0, separator);
            if (!PATH_OPTIONS.contains(name) || paths.containsKey(name)) {
                extra.add(arg);
            } else if (separator >= 0) {
                paths.put(name, new PathOption(i, true, arg.substring(separator + 1)));
            } else if (i + 1 < arguments.size()) {
                paths.put(name, new PathOption(i, false, arguments.get(i + 1)));
                i++;
            } else {
                extra.add(arg);
            }
        }
    }

    String path(String name) {
        var option = paths.get(name);
        return option == null ? "" : option.value();
    }

    String additionalArguments() {
        return String.join("\n", extra);
    }

    String withArguments(Map<String, String> fields, String additional) {
        var updated = new ArrayList<String>();
        boolean keepExtra = additional.equals(additionalArguments());
        int start = 0;
        // Keep interleaved options in place, including the original --option=value spelling.
        for (var entry : paths.entrySet()) {
            String name = entry.getKey();
            var option = entry.getValue();
            if (keepExtra) updated.addAll(arguments.subList(start, option.index()));
            start = option.index() + (option.inline() ? 1 : 2);
            String value = fields.get(name);
            if (value.equals(option.value())) updated.addAll(arguments.subList(option.index(), start));
            else addPath(updated, name, value, option.inline());
        }
        if (keepExtra) updated.addAll(arguments.subList(start, arguments.size()));
        for (String name : PATH_OPTIONS) {
            if (!paths.containsKey(name)) addPath(updated, name, fields.get(name), false);
        }
        if (!keepExtra) additional.lines().filter(s -> !s.isBlank()).forEach(updated::add);
        if (updated.equals(arguments)) return source;
        var result = launch.deepCopy();
        result.add("factorioArgs", JSON.toJsonTree(updated));
        return result.toString();
    }

    private static void addPath(List<String> args, String name, String value, boolean inline) {
        String path = value.strip();
        if (path.isEmpty()) return;
        if (inline) args.add(name + "=" + path);
        else Collections.addAll(args, name, path);
    }
}
