package cn.rosidis.codex;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

class PublicLayoutTest {
    @TempDir Path plugins;

    Path home() {
        return plugins.resolve("rosidis/public");
    }

    Path open() throws IOException {
        return PublicLayout.open(plugins.resolve("RosiCodex"));
    }

    Path old(String rel) throws IOException {
        return write(plugins.resolve("RosiCodex").resolve(rel), "legacy\n");
    }

    Path write(Path path, String data) throws IOException {
        Files.createDirectories(path.getParent());
        return Files.writeString(path, data);
    }

    Path receipt() {
        return home().resolve("system/migration/codex-v1.done");
    }

    Path target() {
        return home().resolve("config/codex.yml");
    }

    Path backup() {
        return home().resolve("backups/codex-v1");
    }

    @Test
    void cleanStartAndSafeDefault() throws Exception {
        assertEquals(home(), open());
        assertFalse(Files.exists(backup()));
        PublicLayout.installDefault(
                target(), new ByteArrayInputStream("new".getBytes(StandardCharsets.UTF_8)));
        old("catalog.yml");
        open();
        PublicLayout.installDefault(target(), new ByteArrayInputStream(new byte[0]));
        assertEquals("new", Files.readString(target()));
    }

    @Test
    void copiesOnceAndIgnoresUnrelatedFiles() throws Exception {
        Path legacy = old("catalog.yml");
        Path ignored = old("unrelated.dat");
        assertEquals(home(), open());
        assertEquals(-1L, Files.mismatch(legacy, target()));
        assertEquals("legacy\n", Files.readString(backup().resolve("files/config/codex.yml")));
        String manifest = Files.readString(backup().resolve("SHA256SUMS"));
        assertTrue(manifest.matches("[a-f0-9]{64}  files/config/codex.yml\n"));
        assertFalse(manifest.contains("unrelated"));
        assertTrue(Files.exists(ignored));
        Files.writeString(target(), "edited");
        Files.writeString(legacy, "old edit");
        open();
        assertEquals("edited", Files.readString(target()));
        assertEquals("legacy\n", Files.readString(backup().resolve("files/config/codex.yml")));
    }

    @Test
    void conflictsStopBeforeCompletionAndCanResume() throws Exception {
        Path legacy = old("catalog.yml");
        write(target(), "changed");
        assertThrows(IOException.class, this::open);
        assertFalse(Files.exists(receipt()));
        assertEquals("changed", Files.readString(target()));
        assertEquals("legacy\n", Files.readString(legacy));
        Files.delete(target());
        open();
        assertEquals(-1L, Files.mismatch(legacy, target()));
        Files.delete(receipt());
        open();
        assertTrue(Files.isRegularFile(receipt()));
    }

    @Test
    void interruptedMigrationRejectsTamperedCopyAndSourceDrift() throws Exception {
        Path legacy = old("catalog.yml");
        open();
        Files.delete(receipt());
        Files.delete(target());
        Files.writeString(legacy, "new source");
        assertThrows(IOException.class, this::open);
        Files.writeString(legacy, "legacy\n");
        Files.writeString(backup().resolve("files/config/codex.yml"), "bad data");
        assertThrows(IOException.class, this::open);
        assertFalse(Files.exists(target()));
        assertFalse(Files.exists(receipt()));
    }

    @Test
    void rejectsBrokenReceipt() throws Exception {
        open();
        Files.writeString(receipt(), "");
        assertThrows(IOException.class, this::open);
    }

    @Test
    void doesNotFollowLinks() throws Exception {
        Path source = old("catalog.yml"), other = old("other.yml");
        Files.delete(source);
        try {
            Files.createSymbolicLink(source, other);
        } catch (UnsupportedOperationException | FileSystemException e) {
            org.junit.jupiter.api.Assumptions.abort("Symbolic links unavailable");
        }
        assertThrows(IOException.class, this::open);
        Files.delete(source);
        old("catalog.yml");
        open();
        Files.delete(target());
        Files.createSymbolicLink(target(), other);
        assertThrows(IOException.class, this::open);
    }

    @Test
    void separatesProgressLocationsAndNarrativeFiles() throws Exception {
        Path player = old("data/progress.properties");
        Path sites = old("data/locations.txt");
        Path story = old("packs/demo/notes.yml");
        old("history.yml");
        old("lost-book.yml");
        old("history-last-good.yml");
        old("journal-cache.yml");
        open();
        Path live = home().resolve("players/codex/progress.properties");
        assertEquals(-1L, Files.mismatch(player, live));
        assertEquals(-1L, Files.mismatch(sites, home().resolve("worlds/locations.txt")));
        assertEquals(-1L, Files.mismatch(story, home().resolve("stories/packs/demo/notes.yml")));
        for (String rel :
                java.util.List.of(
                        "stories/history.yml",
                        "stories/lost-book.yml",
                        "system/cache/history-last-good.yml",
                        "system/cache/journal-cache.yml"))
            assertEquals("legacy\n", Files.readString(home().resolve(rel)));
        Files.delete(live);
        assertThrows(IOException.class, this::open);
        assertFalse(Files.exists(live));
    }

    @Test
    void laterConflictPreventsAnyActiveCopy() throws Exception {
        old("catalog.yml");
        old("data/progress.properties");
        write(home().resolve("players/codex/progress.properties"), "server");
        assertThrows(IOException.class, this::open);
        assertFalse(Files.exists(target()));
    }

    @Test
    void oldSaveSurvivesNewWritesAndRestart() throws Exception {
        var user = java.util.UUID.randomUUID();
        var world = java.util.UUID.randomUUID();
        var before = new Archive(plugins.resolve("RosiCodex/data"));
        before.unlock(user, "check:first");
        var site = Archive.Site.point(world, "check:first", 24, 70, -100, 4);
        before.add(site);
        before.flush();
        open();
        var current = new Archive(home().resolve("players/codex"), home().resolve("worlds"));
        assertTrue(current.unlocked(user, "check:first"));
        assertEquals(site, current.nearest(world, "check:first", 0, 0));
        current.unlock(user, "check:second");
        current.add(Archive.Site.point(world, "check:second", -40, 10, 22, 2));
        current.flush();
        open();
        var after = new Archive(home().resolve("players/codex"), home().resolve("worlds"));
        assertTrue(after.unlocked(user, "check:first"));
        assertTrue(after.unlocked(user, "check:second"));
        assertEquals(2, after.locations());
        assertEquals(1, new Archive(plugins.resolve("RosiCodex/data")).locations());
    }
}
