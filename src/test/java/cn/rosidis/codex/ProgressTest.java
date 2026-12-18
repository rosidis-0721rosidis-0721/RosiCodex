package cn.rosidis.codex;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.*;

class ProgressTest {
    @TempDir Path home;
    UUID a = UUID.randomUUID(), b = UUID.randomUUID();
    String stop = "demo:stop", boss = "demo:guard";
    String base =
            """
            title: Group
            structures:
              legacy_entry: {name: Entry, icon: BREAD}
            """;
    String pack =
            """
            structures:
              demo:stop:
                name: EntryA
                icon: MAP
                section: overworld
                secret: Condition
                keys: [demo:stop]
                unlock:
                  all:
                    - {visits: 'demo:stop', count: 3}
                    - any:
                        - {kills: 'demo:guard'}
                        - {discovered: legacy_entry}
              demo:trail:
                name: Group
                icon: BOOK
                unlock: {unlocked: 'demo:stop'}
            bosses:
              demo:guard:
                name: Target
                parent: demo:stop
                detect: encounter:demo:guard
                icon: IRON_SWORD
            """;

    Catalog make() {
        return new Catalog(JournalImport.combine(base, List.of(pack)));
    }

    @Test
    void firstAndReopen() throws Exception {
        var c = make();
        var data = new Archive(home);
        assertEquals(8, c.scanBudget);
        assertFalse(c.progress.open(data, a, stop));
        for (String loc : List.of("a", "b", "a"))
            data.record(c, a, "abc", UUID.randomUUID().toString(), "visit", stop, loc);
        assertEquals(2, data.visits(a, stop));
        data.paid(a, 333);
        data.record(c, a, "abc", "kill1", "kill", boss, "");
        data.add(Archive.Site.point(a, stop, 1, 2, 3, 6));
        data.flush();
        var v2 =
                new Catalog(
                        JournalImport.combine(base, List.of(pack.replace("EntryA", "Updated"))));
        var next = new Archive(home);
        assertEquals(333, next.last(a));
        assertEquals(1, next.locations());
        assertEquals(1, next.kills(a, boss));
        assertFalse(v2.progress.open(next, a, stop));
        assertEquals(0, next.visits(b, stop));
        assertFalse(next.record(v2, a, "abc", "kill1", "kill", boss, "").changed());
        var res = next.record(v2, a, "abc", "third", "visit", stop, "c");
        assertEquals(List.of(stop, "demo:trail"), res.opened());
        assertTrue(v2.progress.open(next, a, stop));
        assertTrue(next.record(v2, a, "abc", "fourth", "visit", stop, "d").opened().isEmpty());
        next.flush();
        var after = new Archive(home);
        var strict =
                new Catalog(
                        JournalImport.combine(base, List.of(pack.replace("count: 3", "count: 9"))));
        assertTrue(strict.progress.open(after, a, stop));
        assertTrue(strict.progress.evaluate(after, a, null).isEmpty());
        assertEquals(1, after.kills(a, boss));
        assertEquals(next.first(a, stop), after.first(a, stop));
    }

    @Test
    void differentPlayerAndRace() throws Exception {
        var c = make();
        var data = new Archive(home);
        var n = new AtomicInteger();
        IntStream.range(0, 100)
                .parallel()
                .forEach(
                        i -> {
                            n.addAndGet(
                                    data.record(c, a, "feed", "once", "kill", boss, "")
                                            .opened()
                                            .size());
                            data.record(c, b, "feed", "place" + i, "visit", stop, "s" + (i % 3));
                        });
        assertEquals(1, n.get());
        assertEquals(3, data.visits(b, stop));
        assertEquals(1, data.kills(a, boss));
        assertFalse(c.progress.open(data, b, stop));
        assertFalse(c.progress.open(data, a, stop));
        assertTrue(
                data.record(c, b, "feed", "out", "visit", "legacy_entry", "x")
                        .opened()
                        .contains(stop));
        assertThrows(
                IllegalArgumentException.class,
                () -> data.record(c, b, "feed", "out1", "kill", stop, "x"));
    }

    @Test
    void manualPriority() {
        var c =
                new Catalog(
                        JournalImport.combine(
                                base + "  demo:stop: {name: Manual, price: {DIAMOND: 12}}\n",
                                List.of(pack)));
        var e = c.entries.get(stop);
        assertEquals("Manual", e.name());
        assertEquals(List.of(stop), e.keys());
        assertEquals(1, e.price().size());
        assertThrows(
                IllegalArgumentException.class,
                () -> JournalImport.combine(base, List.of(pack, pack)));
    }

    @Test
    void oldEntryBinding() throws Exception {
        String manual =
                base + "  old_outpost: {name: Manual, icon: LANTERN, keys: ['demo:stop']}\n";
        var combined = JournalImport.combine(manual, List.of(pack));
        var c = new Catalog(combined);
        assertEquals("old_outpost", c.resolve(stop));
        assertEquals("old_outpost", c.entries.get(boss).parent());
        var db = new Archive(home);
        db.explore(a, "old_outpost", 1000);
        db.flush();
        assertEquals(1000, new Archive(home).first(a, c.resolve(stop)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        JournalImport.combine(
                                "bindings: {'demo:stop': 'demo:guard','demo:guard': 'demo:stop'}\n"
                                        + manual,
                                List.of(pack)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        JournalImport.combine(
                                "bindings: {'demo:stop': 'legacy_entry'}\n" + manual,
                                List.of(pack)));
    }

    @Test
    void invalidGraph() {
        for (String clause :
                List.of(
                        "{unlocked: 'demo:trail'}",
                        "{visits: 'demo:guard'}",
                        "{all: []}",
                        "{kills: bad}",
                        "{visits: legacy_entry, count: -1}",
                        "{discovered: legacy_entry, count: 2}")) {
            String bad = pack.replace("{unlocked: 'demo:stop'}", clause);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new Catalog(JournalImport.combine(base, List.of(bad))));
        }
    }

    @Test
    void sharedBudget() {
        var tokens = new ScanBudget();
        for (int n : new int[] {96, 8, 0, 8}) {
            tokens.refill(n);
            assertEquals(
                    n, IntStream.range(0, 10000).parallel().filter(i -> tokens.take()).count());
            assertFalse(tokens.take());
        }
    }

    @Test
    void legacy() throws Exception {
        var data = new Archive(home);
        data.explore(a, "legacy_entry", 100);
        data.paid(a, 1000);
        data.flush();
        var c = make();
        var n = new Archive(home);
        assertTrue(c.progress.open(n, a, "legacy_entry"));
        assertEquals(1, n.visits(a, "legacy_entry"));
        assertEquals(1000, n.last(a));
        assertEquals(100, n.first(a, "legacy_entry"));
        assertEquals(0, new Catalog("scan-budget: 0\nlocate-radius: 0\n" + base).scanBudget);
    }
}
