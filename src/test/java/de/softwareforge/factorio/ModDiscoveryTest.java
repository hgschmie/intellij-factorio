package de.softwareforge.factorio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ModDiscoveryTest {
    @TempDir Path root;
    private Path mod(String dir,String name) throws Exception {Path p=root.resolve(dir);ModSkeleton.create(p,new ModSkeleton.Metadata(name,name,"Test","","2.1"));return p;}

    @Test void onlyDirectSourcesMustUseTheModName() throws Exception {
        Path mods = root.resolve("home/mods");
        var direct = ModDiscovery.read("a", mod("home/mods/first", "first"));
        var mismatch = ModDiscovery.read("b", mod("home/mods/checkout", "second"));
        Path alias = Files.createSymbolicLink(root.resolve("home-alias"), mods.getParent());
        assertEquals(ModLocation.State.DIRECT, ModLocation.inspect(direct, alias.resolve("mods")).state());
        var wrong = ModLocation.inspect(mismatch, mods);
        assertEquals(ModLocation.State.WRONG_NAME, wrong.state());
        assertEquals(mods.resolve("second"), wrong.entry());
        assertThrows(java.io.IOException.class, () -> wrong.setLinked(true));
        assertFalse(Files.exists(wrong.entry()));
    }

    @Test void externalLinkUsesOnlyInfoNameAndSurvivesVersionChanges() throws Exception {
        Path mods = root.resolve("game home/mods");
        var mod = ModDiscovery.read("module", mod("repo with spaces", "my-mod"));
        var location = ModLocation.inspect(mod, mods);
        assertEquals(ModLocation.State.EXTERNAL, location.state());
        location.setLinked(true);
        Path link = mods.resolve("my-mod");
        assertTrue(Files.isSymbolicLink(link));
        assertTrue(Files.isSameFile(mod.root(), link));
        assertFalse(Files.exists(mods.resolve("my-mod_0.1.0")));
        var linked = ModLocation.inspect(ModDiscovery.read("module", link), mods);
        assertEquals(ModLocation.State.LINKED, linked.state());
        Path info = mod.root().resolve("info.json");
        Files.writeString(info, Files.readString(info).replace("0.1.0", "0.2.0"));
        linked.setLinked(false);
        assertFalse(Files.exists(link, LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.isRegularFile(info));
    }

    @Test void preservesOtherEntriesEvenIfTheyReplaceTheLinkAfterSelection() throws Exception {
        Path mods = Files.createDirectories(root.resolve("home/mods"));
        var mod = ModDiscovery.read("module", mod("source", "my-mod"));
        var external = ModLocation.inspect(mod, mods);
        Path entry = external.entry();
        Files.createSymbolicLink(entry, mods.relativize(mod.root()));
        var linked = ModLocation.inspect(mod, mods);
        assertEquals(ModLocation.State.LINKED, linked.state());
        Files.delete(entry);
        Path other = root.resolve("other");
        Files.createSymbolicLink(entry, other);
        assertEquals(ModLocation.State.OCCUPIED, ModLocation.inspect(mod, mods).state());
        assertThrows(java.io.IOException.class, () -> external.setLinked(true));
        assertThrows(java.io.IOException.class, () -> linked.setLinked(false));
        Files.createDirectory(other);
        assertThrows(java.io.IOException.class, () -> linked.setLinked(false));
        assertEquals(other, Files.readSymbolicLink(entry));
        Files.delete(entry);
        Files.createDirectory(entry);
        assertThrows(java.io.IOException.class, () -> linked.setLinked(false));
        assertThrows(java.io.IOException.class, () -> external.setLinked(true));
        assertTrue(Files.isDirectory(entry));
    }

    @Test void rejectsRecursiveLinksAndStaleModNames() throws Exception {
        var mod = ModDiscovery.read("module", mod("source", "my-mod"));
        var recursive = ModLocation.inspect(mod, mod.root().resolve("home/mods"));
        assertEquals(ModLocation.State.INVALID_HOME, recursive.state());
        assertThrows(java.io.IOException.class, () -> recursive.setLinked(true));
        var external = ModLocation.inspect(mod, root.resolve("mods"));
        Path info = mod.root().resolve("info.json");
        Files.writeString(info, Files.readString(info).replace("my-mod", "renamed"));
        assertThrows(java.io.IOException.class, () -> external.setLinked(true));
        assertFalse(Files.exists(root.resolve("mods")));
    }

    @Test void findsExternalRootsAndKeepsLocalContextSeparate() throws Exception {
        Path a=mod("outside-a/mod","a"),b=mod("outside-b/mod","b");
        var result=ModDiscovery.discover(List.of(new ModDiscovery.Candidate("a",a),new ModDiscovery.Candidate("b",b)));
        assertEquals(2,result.mods().size());assertTrue(result.errors().isEmpty());
        assertEquals("a",ModDiscovery.containing(result.mods(),a.resolve("scripts/helper.lua")).name());
        assertEquals("b",ModDiscovery.containing(result.mods(),b.resolve("scripts/helper.lua")).name());
        assertNull(ModDiscovery.containing(result.mods(),root.resolve("unrelated.lua")));
    }
    @Test void rejectsDuplicateIdentitiesAndAmbiguousModuleRoots() throws Exception {
        Path a=mod("a","same"),b=mod("b","same");
        var result=ModDiscovery.discover(List.of(new ModDiscovery.Candidate("a",a),new ModDiscovery.Candidate("b",b)));
        assertTrue(result.mods().isEmpty());assertEquals(1,result.errors().size());
        Path c=mod("c","different");
        assertTrue(ModDiscovery.discover(List.of(new ModDiscovery.Candidate("module",a),new ModDiscovery.Candidate("module",c))).mods().isEmpty());
    }
    @Test void ignoresNestedDependenciesAndReportsInvalidMetadata() throws Exception {
        mod("container/nested","nested");
        var result=ModDiscovery.discover(List.of(new ModDiscovery.Candidate("container",root.resolve("container"))));assertTrue(result.mods().isEmpty());
        Files.writeString(root.resolve("container/info.json"),"{}");
        assertEquals(1,ModDiscovery.discover(List.of(new ModDiscovery.Candidate("container",root.resolve("container")))).errors().size());
    }
    @Test void deduplicatesSymlinkAndLegacyRoot() throws Exception {
        Path a=mod("a","a"),link=root.resolve("link");Files.createSymbolicLink(link,a);
        var result=ModDiscovery.discover(List.of(new ModDiscovery.Candidate("module",a),new ModDiscovery.Candidate("Legacy mod",link)));
        assertEquals(1,result.mods().size());assertEquals("module",result.mods().getFirst().module());
    }
    @Test void locatesMissingFilesThroughSymlinkedParents() throws Exception {
        Path a=mod("real/a","a"),b=mod("real/b","b");
        Path alias=root.resolve("alias");
        Files.createSymbolicLink(alias,root.resolve("real").toRealPath());
        var mods=ModDiscovery.discover(List.of(new ModDiscovery.Candidate("a",a),new ModDiscovery.Candidate("b",b))).mods();
        var expected=mods.stream().filter(m->m.name().equals("a")).findFirst().orElseThrow();
        Path missing=alias.resolve("a/scripts/new/nested/helper.lua");
        assertFalse(Files.exists(missing));
        assertEquals(expected,ModDiscovery.containing(mods,missing));
        assertEquals(expected,ModDiscovery.containing(mods,alias.resolve("a/control.lua")));
        Path deleted=Files.writeString(a.resolve("scripts/deleted.lua"),"return {}");
        Files.delete(deleted);
        assertEquals(expected,ModDiscovery.containing(mods,alias.resolve("a/scripts/deleted.lua")));
        assertNull(ModDiscovery.containing(mods,alias.resolve("unrelated/new.lua")));
        Path other=alias.resolve("a/scripts/other");
        Files.createSymbolicLink(other,b.toRealPath());
        assertEquals("b",Objects.requireNonNull(ModDiscovery.containing(mods,other.resolve("new.lua"))).name());
    }
    @Test void refreshDropsRemovedAndInvalidModsAndAcceptsRepairs() throws Exception {
        Path a=mod("a","a"),b=mod("b","b");
        var candidates=List.of(new ModDiscovery.Candidate("a",a),new ModDiscovery.Candidate("b",b));
        String valid=Files.readString(b.resolve("info.json"));
        Files.writeString(b.resolve("info.json"),"invalid JSON");
        var invalid=ModDiscovery.discover(candidates);
        assertEquals(List.of("a"),invalid.mods().stream().map(ModDiscovery.Mod::name).toList());
        assertEquals(1,invalid.errors().size());
        Files.writeString(b.resolve("info.json"),valid);
        assertEquals(2,ModDiscovery.discover(candidates).mods().size());
        Files.delete(b.resolve("info.json"));
        assertEquals(1,ModDiscovery.discover(candidates).mods().size());
        assertTrue(ModDiscovery.discover(List.of()).mods().isEmpty());
    }
}
