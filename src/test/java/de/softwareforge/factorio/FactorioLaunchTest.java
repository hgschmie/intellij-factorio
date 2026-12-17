package de.softwareforge.factorio;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FactorioLaunchTest {
    @Test void addsOptionsWithoutReplacingUnrelatedLaunchSettings() {
        String original = "{ \"request\": \"launch\", \"custom\": null }";
        var launch = new FactorioLaunch(original);
        assertEquals(original, launch.withArguments(Map.of("--config", "", "--mod-directory", "", "--load-game", ""), ""));
        var updated = launch.withArguments(Map.of("--config", " profile.ini ", "--mod-directory", " test mods ",
            "--load-game", "  a save.zip  "), "--verbose\n--disable-audio");
        assertEquals(JsonParser.parseString("""
            {"request":"launch","custom":null,"factorioArgs":["--load-game","a save.zip","--mod-directory",
             "test mods","--config","profile.ini","--verbose","--disable-audio"]}
            """), JsonParser.parseString(updated));
    }

    @Test void editsAndClearsPathsWithoutRewritingOtherArguments() {
        var launch = new FactorioLaunch("""
            {"factorioArgs":["--verbose","--config","a.ini","--mod-directory=old","--other","value with spaces"]}
            """);
        assertEquals("--verbose\n--other\nvalue with spaces", launch.additionalArguments());
        var updated = launch.withArguments(Map.of("--config", " b.ini ", "--mod-directory", "  ", "--load-game", ""),
            launch.additionalArguments());
        assertEquals(JsonParser.parseString("""
            {"factorioArgs":["--verbose","--config","b.ini","--other","value with spaces"]}
            """), JsonParser.parseString(updated));
    }

    @Test void trimsOnlyEditedPaths() {
        String source = """
            {"factorioArgs":["-c","own.ini","--load-game"," saved.zip","--mod-directory=old"]}
            """;
        var launch = new FactorioLaunch(source);
        var updated = launch.withArguments(Map.of("--config", "", "--load-game", " saved.zip",
            "--mod-directory", "  new mods  "), launch.additionalArguments());
        assertEquals(JsonParser.parseString(source.replace("=old", "=new mods")), JsonParser.parseString(updated));
    }
}
