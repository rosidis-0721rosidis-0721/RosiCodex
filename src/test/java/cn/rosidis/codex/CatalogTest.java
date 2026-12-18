package cn.rosidis.codex;

import static org.junit.jupiter.api.Assertions.*;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.*;

class CatalogTest {
    @TempDir Path dir;

    Catalog blank() throws Exception {
        try (var in = getClass().getResourceAsStream("/catalog.yml")) {
            return new Catalog(
                    new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    @Test
    void emptyStartupAndRoutes() throws Exception {
        var c = blank();
        assertTrue(c.entries.isEmpty());
        for (var s : Section.values())
            for (var tab : Route.Tab.values()) {
                var r = new Route(s, tab, 0);
                assertEquals(
                        r, Route.parse(r.command().substring("/rosicodex ".length()).split(" ")));
                assertTrue(r.entries(c).isEmpty());
            }
        assertEquals(1, Route.pages(0));
        assertEquals(2, Route.pages(22));
        for (int n = 1; n <= Route.CAPACITY; n++) {
            Set<Integer> used = new HashSet<>(List.of(1, 3, 5, 7, 45, 49, 53));
            for (int i = 0; i < n; i++) assertTrue(used.add(Route.slot(i, n)));
        }
    }

    @Test
    void stableIdsAndNoDoubleImport() throws Exception {
        var c = blank();
        var row = Map.of("key", "test:a", "section", "end", "chest", "test:b");
        c.merge(Map.of("test:a", row));
        c.merge(Map.of("test:a", row));
        assertEquals(1, c.synced);
        var e = c.byKey.get("test:a");
        assertEquals(e, c.byChest.get("test:b"));
        assertEquals(Catalog.autoId("test:a"), e.id());
        assertEquals(Section.END, c.location(e).section());
        assertTrue(e.price().isEmpty());
        assertFalse(c.location(e).accepts(org.bukkit.World.Environment.NORMAL));
        assertEquals(0, blank().entries.size());
    }

    @Test
    void localPriorityAndOptOut() {
        var c =
                new Catalog(
                        "title: Test\n"
                            + "structures:\n"
                            + "  a:\n"
                            + "    name: A\n"
                            + "    icon: MAP\n"
                            + "    keys: [test:a]\n");
        c.merge(Map.of("test:a", Map.of("key", "test:a")));
        assertEquals("a", c.byKey.get("test:a").id());
        assertEquals(0, c.synced);
        c = new Catalog("title: Test\nauto-sync: false\nstructures: {}\n");
        c.merge(Map.of("test:a", Map.of("key", "test:a")));
        assertTrue(c.entries.isEmpty());
    }

    @Test
    void savesAndKeepsWorldsSeparate() throws Exception {
        var a = new Archive(dir);
        UUID u = UUID.randomUUID(), w = UUID.randomUUID();
        a.explore(u, "a", 1);
        a.win(u, "b");
        a.add(Archive.Site.point(w, "a", 40, 70, -300, 3));
        a.flush();
        var b = new Archive(dir);
        assertEquals(1, b.first(u, "a"));
        assertEquals(1, b.kills(u, "b"));
        assertNotNull(b.nearest(w, "a", 10, 20));
        assertNull(b.nearest(UUID.randomUUID(), "a", 10, 20));
    }

    @Test
    void noPartialPayment() {
        var bill = Map.of(Material.DIAMOND, 4);
        var stacks = new Material[] {Material.DIAMOND, null, Material.DIAMOND};
        assertNull(Price.plan(bill, stacks, new int[] {2, 6, 1}));
        assertArrayEquals(new int[] {2, 0, 2}, Price.plan(bill, stacks, new int[] {2, 6, 3}));
    }

    @Test
    void groupCreditsOnlyOnce() throws Exception {
        var a = new Archive(dir);
        UUID group = UUID.randomUUID();
        assertFalse(a.lastMember(group, 1, 2, 0));
        assertTrue(a.lastMember(group, 0, 2, 0));
        assertFalse(a.lastMember(group, 0, 2, 0));
    }

    @Test
    void olderInterfacesDoNotImportVanillaKeys() {
        var inputs =
                Catalog.legacyRows(
                        Map.of(
                                "test",
                                "structures: [{structure: 'minecraft:a'}, {structure: 'test:x'}]"));
        assertEquals(Set.of("test:x"), inputs.keySet());
    }

    @Test
    void booksAndParentMapping(@TempDir Path home) throws Exception {
        String y =
                "title: Test\n"
                    + "structures:\n"
                    + "  a:\n"
                    + "    name: A\n"
                    + "    section: end\n"
                    + "    icon: MAP\n"
                    + "bosses:\n"
                    + "  b:\n"
                    + "    name: B\n"
                    + "    icon: BOOK\n"
                    + "    parent: a\n"
                    + "    detect: 'encounter:b'\n"
                    + "    secret: hidden\n";
        var c = new Catalog(y);
        var e = c.entries.get("b");
        var r = new Route(Section.END, Route.Tab.BOSS, 0);
        assertEquals(List.of(e), r.entries(c));
        var store = new Archive(home);
        UUID u = UUID.randomUUID();
        assertFalse(Books.render(c, store, u, e, r).pages().toString().contains("hidden"));
        store.win(u, "b");
        assertTrue(Books.render(c, store, u, e, r).pages().toString().contains("hidden"));
    }
}
